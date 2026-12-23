package org.positronicbrain.robbie.phone.ui

import kotlinx.coroutines.CancellationException
import org.positronicbrain.robbie.core.withQueued
import org.positronicbrain.robbie.core.namingPatches
import org.positronicbrain.robbie.core.applyCorrection
import org.positronicbrain.robbie.core.TranscriptPatch
import org.positronicbrain.robbie.core.moveProblem
import org.positronicbrain.robbie.core.movedTo
import org.positronicbrain.robbie.core.after
import org.positronicbrain.robbie.core.heldWords
import org.positronicbrain.robbie.core.heldForMission
import org.positronicbrain.robbie.core.MissionMoved
import org.positronicbrain.robbie.core.CapturePhase
import org.positronicbrain.robbie.core.RenameResult
import org.positronicbrain.robbie.core.renameProblem
import org.positronicbrain.robbie.core.noteName
import org.positronicbrain.robbie.core.Naming
import org.positronicbrain.robbie.core.label
import org.positronicbrain.robbie.core.Asked
import org.positronicbrain.robbie.core.askedWithout
import org.positronicbrain.robbie.core.claimAnswers
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.positronicbrain.robbie.core.AccountBook
import org.positronicbrain.robbie.core.AttentionPreferences
import org.positronicbrain.robbie.core.BrainClient
import org.positronicbrain.robbie.core.CaptureTarget
import org.positronicbrain.robbie.core.Space
import org.positronicbrain.robbie.core.writable
import org.positronicbrain.robbie.core.inSpaces
import org.positronicbrain.robbie.core.isUnresolvedOwner
import org.positronicbrain.robbie.core.WatchHandoff
import org.positronicbrain.robbie.core.AudioEvidence
import org.positronicbrain.robbie.core.AudioEvidenceDetail
import org.positronicbrain.robbie.core.Belief
import org.positronicbrain.robbie.core.BeliefGraph
import org.positronicbrain.robbie.core.GraphPoint
import org.positronicbrain.robbie.core.PairingQr
import org.positronicbrain.robbie.core.graphChoice
import org.positronicbrain.robbie.core.inDisplayOrder
import org.positronicbrain.robbie.core.layoutBySpace
import org.positronicbrain.robbie.core.SearchHit
import org.positronicbrain.robbie.core.CommandDao
import org.positronicbrain.robbie.core.DeviceSummary
import org.positronicbrain.robbie.core.DeletionPreview
import org.positronicbrain.robbie.core.Removal
import org.positronicbrain.robbie.core.deleteNote
import org.positronicbrain.robbie.core.deletionProblem
import org.positronicbrain.robbie.core.eraseFromPhone
import org.positronicbrain.robbie.core.BrainError
import org.positronicbrain.robbie.core.MissionListItem
import org.positronicbrain.robbie.core.MissionSnapshot
import org.positronicbrain.robbie.core.OpenQuestion
import org.positronicbrain.robbie.core.TimelineEntry
import org.positronicbrain.robbie.core.missionCreateCommand
import org.positronicbrain.robbie.core.missionTransitionCommand
import org.positronicbrain.robbie.core.toOpenQuestion
import org.positronicbrain.robbie.core.isTerminalMissionState
import org.positronicbrain.robbie.core.missionStateName
import org.positronicbrain.robbie.core.openLoopAnswerCommand
import org.positronicbrain.robbie.core.openLoopDismissCommand
import org.positronicbrain.robbie.core.orderOpenQuestions
import org.positronicbrain.robbie.core.Notification
import org.positronicbrain.robbie.core.OutboxDao
import org.positronicbrain.robbie.core.OutboxNote
import org.positronicbrain.robbie.core.PendingCommand
import org.positronicbrain.robbie.core.GraphNode
import org.positronicbrain.robbie.core.LocalNote
import org.positronicbrain.robbie.core.NOTE_KIND_AUDIO
import org.positronicbrain.robbie.core.NOTE_KIND_TEXT
import org.positronicbrain.robbie.core.NoteDetail
import org.positronicbrain.robbie.core.NoteListItem
import org.positronicbrain.robbie.core.NotesPage
import org.positronicbrain.robbie.core.NotesQuery
import org.positronicbrain.robbie.core.NotesSource
import org.positronicbrain.robbie.core.Throttle
import org.positronicbrain.robbie.core.Unsent
import org.positronicbrain.robbie.core.asDetail
import org.positronicbrain.robbie.core.asNote
import org.positronicbrain.robbie.core.asVoiceNote
import org.positronicbrain.robbie.core.claimsOn
import org.positronicbrain.robbie.core.confirmListed
import org.positronicbrain.robbie.core.firstPage
import org.positronicbrain.robbie.core.newestNotesFirst
import org.positronicbrain.robbie.core.offlinePage
import org.positronicbrain.robbie.core.sentIds
import org.positronicbrain.robbie.core.unsent
import org.positronicbrain.robbie.core.ReviewClaim
import org.positronicbrain.robbie.core.Stray
import org.positronicbrain.robbie.core.TranscriptEdit
import org.positronicbrain.robbie.core.TranscriptSegment
import org.positronicbrain.robbie.core.acceptCommand
import org.positronicbrain.robbie.core.RequestGuard
import org.positronicbrain.robbie.core.rereadWhileMore
import org.positronicbrain.robbie.core.claimProposalCommand
import org.positronicbrain.robbie.core.claimRetractCommand
import org.positronicbrain.robbie.core.textCaptureCommand
import org.positronicbrain.robbie.core.transcriptCorrectionCommand
import org.positronicbrain.robbie.core.transcriptPatches
import org.positronicbrain.robbie.core.LatestOnly
import org.positronicbrain.robbie.core.queuedViewOffMain
import org.positronicbrain.robbie.core.queueNoteDecision
import org.positronicbrain.robbie.core.QueuedView
import org.positronicbrain.robbie.core.LatestRequest
import org.positronicbrain.robbie.core.EntityChoices
import org.positronicbrain.robbie.core.NoteDecision
import org.positronicbrain.robbie.core.NoteLink
import org.positronicbrain.robbie.core.NoteMissions
import org.positronicbrain.robbie.core.WaitingNote
import org.positronicbrain.robbie.core.localNotesOffMain
import org.positronicbrain.robbie.core.missionEntitiesCommand
import org.positronicbrain.robbie.core.moreNotes
import org.positronicbrain.robbie.core.waitingNotes
import org.positronicbrain.robbie.phone.RobbieApp
import org.positronicbrain.robbie.phone.sync.InboxWorker
import org.positronicbrain.robbie.phone.sync.UploadWorker

private const val RESUME_REFRESH_MS = 60_000L
private const val SEARCH_DEBOUNCE_MS = 300L
private const val VERIFY_OPENED_MS = 60 * 60_000L
private const val CANNOT_WRITE_MISSION = "You can no longer write to this mission's organization."
private const val NOWHERE_TO_WRITE = "You can only read, so there is nowhere to save this."

/** [running] and [reportFor] are space ids. */
data class RereadState(
    val supported: Boolean = false,
    val running: String? = null,
    val reportFor: String? = null,
    val report: String? = null,
)

data class NotesState(
    /** True once this phone holds a device credential (spec §7.5). */
    val paired: Boolean = false,
    /** The signed-in account's spaces, readable ones included. */
    val spaces: List<Space> = emptyList(),
    /** Where the next capture goes; null when nothing may be written. */
    val destination: Space? = null,
    /** The space the lists are narrowed to, null for all. Never affects capture. */
    val viewFilter: String? = null,
    /** The one space the graph shows; null is all of them. */
    val graphSpace: String? = null,
    val queued: List<OutboxNote> = emptyList(),
    /** Watch notes recorded while nobody was paired, waiting for someone to say they are theirs. */
    val unownedWatchNotes: List<WatchHandoff.Unowned> = emptyList(),
    /** Unsent items from a pairing that cannot be matched to anyone. When and what kind only. */
    val strays: List<Stray> = emptyList(),
    /** Decisions waiting for a network: corrections and citations (§17.3). */
    val queuedCommands: List<PendingCommand> = emptyList(),
    /** The first page of each space, voice and written, newest first. */
    val notes: List<NoteListItem> = emptyList(),
    /** How many each space holds in all. */
    val noteTotals: Map<String, Int> = emptyMap(),
    /** OLD_SERVER when written notes cannot be listed. */
    val notesSource: NotesSource = NotesSource.SERVER,
    /** What this phone made and the list has not shown yet. */
    val local: List<LocalNote> = emptyList(),
    /** The server has answered, or accepted something, since this screen opened. */
    val reached: Boolean = false,
    val allNotes: AllNotes = AllNotes(),
    /** The written note that is open, and what the brain holds that rests on it. */
    val written: NoteDetail? = null,
    val writtenClaims: List<GraphNode> = emptyList(),
    /** Reading corrected notes again, offered only once the server has shown it can. */
    val reread: RereadState = RereadState(),
    val interrupted: String? = null,
    val open: AudioEvidenceDetail? = null,
    /** Set while a note is being fetched and there was nothing cached to show meanwhile. */
    val openingNote: Boolean = false,
    val missions: List<MissionListItem> = emptyList(),
    /** The inbox (§5.1). Cached, so it is readable with no signal. */
    val notifications: List<Notification> = emptyList(),
    val unreadCount: Int = 0,
    val preferences: AttentionPreferences? = null,
    val devices: List<DeviceSummary> = emptyList(),
    /** Claims waiting on this person (§3.4). Null until first loaded. */
    val review: List<ReviewClaim>? = null,
    val loadingReview: Boolean = false,
    /** What the brain believes now (§3.4). Null until first loaded; not cached, like [review]. */
    val known: List<Belief>? = null,
    /** More were believed than one page holds; the list says so rather than looking complete. */
    val knownTruncated: Boolean = false,
    /**
     * The cut left out recent claims, not old ones: the server ignored `order=newest` (it is
     * older than that parameter). The screen must not call this page "the most recent".
     */
    val knownMissesRecent: Boolean = false,
    /** The last search, kept so going back to the results does not search again. */
    val searchQuery: String = "",
    val searchHits: List<SearchHit> = emptyList(),
    val searchDegraded: List<String> = emptyList(),
    val searching: Boolean = false,
    /** True once a search has answered, so "nothing found" is not shown before anything was asked. */
    val searched: Boolean = false,
    val loadingKnown: Boolean = false,
    /** How what the brain believes hangs together, laid out once per load in a 1000×1000 area. */
    val graph: BeliefGraph? = null,
    val graphLayout: Map<String, GraphPoint> = emptyMap(),
    val loadingGraph: Boolean = false,
    val error: String? = null,
    val loading: Boolean = false,
    /**
     * A refresh the person asked for, by pulling the list down.
     *
     * Kept apart from [loading], which belongs to pairing. A pull-to-refresh spinner that also
     * appeared while a note uploaded would be reporting the wrong thing — the person asked "is
     * there anything new", and the honest answer is about that question only.
     */
    val refreshing: Boolean = false,
    /**
     * The first refresh of this session has answered, or failed. Until then an empty list means
     * "not asked yet", and the home screen shows that it is asking rather than "nothing here".
     */
    val settled: Boolean = false,
    /** Every mission, closed ones included, for the missions screen. Null until first read. */
    val allMissions: List<MissionListItem>? = null,
    val loadingMissions: Boolean = false,
    /** The mission open on the detail screen, and what happened to it. */
    val mission: MissionSnapshot? = null,
    val missionTimeline: List<TimelineEntry> = emptyList(),
    val loadingMission: Boolean = false,
    /** Open questions across open missions, ordered for answering. Null until first read. */
    val openQuestions: List<OpenQuestion>? = null,
    val loadingQuestions: Boolean = false,
    /** Every open question, loose or on a mission. Null until read; the home's "needs you". */
    val openQuestionCount: Int? = null,
    /** A short confirmation to show once, then dismiss. */
    val message: String? = null,
    val savingTranscript: Boolean = false,
    /** The voices of the open note being named. */
    val namingVoices: VoiceNaming? = null,
    /**
     * The screen is showing what the phone remembered, not what the server currently holds.
     *
     * §17.3 — "mostrar claramente que el contexto puede estar obsoleto". A stale list that does
     * not say it is stale is worse than an empty one.
     */
    val fromCache: Boolean = false,
    /** Notes that may belong to a mission. Null until read, and from a server too old to say. */
    val suggestions: List<WaitingNote>? = null,
    /** The missions of the note that is open. */
    val noteMissions: NoteMissionsView? = null,
    /** The entities of the open mission's space, for saying what it is about. */
    val entities: EntityChoices? = null,
    /** What the screens read out of [queuedCommands]. */
    val pendingView: QueuedView = QueuedView(),
    /** A note or mission that was open and that the server no longer has. */
    val goneNote: String? = null,
    val goneMission: String? = null,
    /** The last link or unlink, offered for taking back. */
    val undo: Undo? = null,
    /** What deleting the open note would do, once the server has said; by evidence id. */
    val deletable: Pair<String, DeletionPreview>? = null,
    /** The open mission, when this person may move it. */
    val movableMission: String? = null,
    /** The move being confirmed. */
    val moving: MissionMoving? = null,
    /** The name being edited. */
    val renaming: Renaming? = null,
    /** Whether the server can rename. Null until it has been asked. */
    val canRename: Boolean? = null,
    /** The row of a recording just stopped, until the person has been told. */
    val savedRecording: String? = null,
    /** The deletion being confirmed. */
    val deletion: PendingDeletion? = null,
    /** The ids a note just deleted was shown under: its screen closes and says so. */
    val deleted: Set<String> = emptySet(),
)

/** [focus] is the label whose field starts with the cursor, when one was tapped. */
data class VoiceNaming(
    val evidenceId: String,
    val focus: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

data class PendingDeletion(
    /** The evidence id, or this phone's row id while [preview] is null. */
    val id: String,
    val kind: String,
    val spaceId: String,
    /** Null for something that has not been sent. */
    val preview: DeletionPreview?,
    /** Every id its screen may be open under. */
    val shownAs: Set<String> = setOf(id),
    val busy: Boolean = false,
    val error: String? = null,
)

/** [unsupported] hides the whole section; [failed] is "could not be read just now". */
data class NoteMissionsView(
    val evidenceId: String,
    val answer: NoteMissions? = null,
    val failed: Boolean = false,
    val unsupported: Boolean = false,
)

/** What "Undo" would decide: the opposite of what was just done. */
data class Undo(
    val id: Long,
    val message: String,
    val decision: NoteDecision,
    val spaceId: String,
    val link: NoteLink,
)

/** The "All notes" screen. Kept here so filters and pages survive opening a note. */
data class AllNotes(
    val text: String = "",
    val kind: String? = null,
    val page: NotesPage = NotesPage(),
    val opened: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val refreshing: Boolean = false,
    val moreFailed: Boolean = false,
)

/**
 * The state behind every screen.
 *
 * The ordering that matters: a recording becomes an outbox row before any network call is
 * attempted, and the screen shows queued notes above sent ones. Someone who records on a train
 * should see their note immediately, marked as waiting — not a spinner, and not nothing.
 */
class NotesViewModel(private val app: RobbieApp) : ViewModel() {

    private val dao: OutboxDao = app.database.outbox()
    private val commands: CommandDao = app.database.commands()
    private val _state = MutableStateFlow(NotesState())
    val state: StateFlow<NotesState> = _state.asStateFlow()
    private val pairing: Long get() = app.pairing

    /** Every queued row, whoever's; the screen only ever gets the signed-in account's. */
    private var allQueued: List<OutboxNote> = emptyList()
    private var allCommands: List<PendingCommand> = emptyList()

    private var sentRecordings: Set<String>? = null
    private var sentCommands: Set<String>? = null
    private var answeredClaims: Set<String>? = null
    private val resumeRefresh = Throttle(RESUME_REFRESH_MS)
    private var notesRequest = 0
    private var notesDebounce: Job? = null
    private val homeLatest = LatestOnly()
    private val verifyOpened = Throttle(VERIFY_OPENED_MS)
    private var localJob: Job? = null
    private var undoId = 0L
    private var missionRequest = 0
    private var noteMissionsRequest = 0
    private val suggestionRequests = LatestRequest<List<String>>()
    private val entityRequests = LatestRequest<String>()
    private val decisionOrder = Mutex()

    init {
        _state.value = _state.value.copy(paired = app.credentials.load() != null)
        viewModelScope.launch {
            app.savedRecording.collect { _state.value = _state.value.copy(savedRecording = it) }
        }
        viewModelScope.launch {
            dao.watchAll().collect {
                allQueued = it
                publishQueues()
                val sent = sentIds(it, emptyList())
                val contact = sentRecordings?.let { before -> (sent - before).isNotEmpty() } == true
                sentRecordings = sent
                if (contact) serverAccepted()
            }
        }
        viewModelScope.launch {
            commands.watchAll().collect {
                allCommands = it
                publishQueues()
                val sent = sentIds(emptyList(), it)
                val contact = sentCommands?.let { before -> (sent - before).isNotEmpty() } == true
                sentCommands = sent
                if (contact) serverAccepted()
                // Refusals too: each one says the queue on screen is not what the server holds.
                val answers = claimAnswers(it)
                val answered = answeredClaims?.let { before -> (answers - before).isNotEmpty() } == true
                answeredClaims = answers
                if (answered) loadReview(keepError = true)
            }
        }
        viewModelScope.launch {
            app.accounts.book.collect { book ->
                applyBook(book)
                publishQueues()
                loadWatchNotes()
            }
        }
        viewModelScope.launch { app.watchArrivals.collect { loadWatchNotes() } }
        viewModelScope.launch { app.interrupted.collect { _state.value = _state.value.copy(interrupted = it) } }
        // What this phone already knows, before any network call — §17.1. A cold start with no
        // signal used to show an empty list, which is indistinguishable from having no notes.
        val started = pairing
        if (_state.value.paired) viewModelScope.launch { showCached(started) }
        resumeRefresh.due(SystemClock.elapsedRealtime())
        refresh()
    }

    /** An upload that went through is contact with the server, and the list has moved. */
    private fun serverAccepted() {
        _state.value = _state.value.copy(reached = true, error = null)
        refresh()
        reloadMissionViews()
    }

    /** What is open may show a decision that has just arrived: read it again. */
    private fun reloadMissionViews(keepError: Boolean = false) {
        _state.value.mission?.let { openMission(it.mission.id, keepError) }
        _state.value.noteMissions?.takeIf { !it.unsupported }?.let { loadNoteMissions(it.evidenceId) }
    }

    /** Coming back to the app: membership and lists may have changed meanwhile. */
    fun onResume() {
        if (_state.value.paired && resumeRefresh.due(SystemClock.elapsedRealtime())) refresh()
    }

    fun acknowledgeInterrupted() = app.acknowledgeInterrupted()

    fun unsentItems(): Unsent = unsent(_state.value.queued, _state.value.queuedCommands)

    private fun publishQueues() {
        val state = _state.value
        val book = app.accounts.book.value
        val device = app.credentials.load()?.deviceId?.takeIf { state.paired }
        val recordings = allQueued.filter { book.showsRow(it.accountId, device) }
        val decisions = allCommands.filter { book.showsRow(it.accountId, device) }
        _state.value = state.copy(
            queued = recordings,
            queuedCommands = decisions,
            strays = app.accountSync.strays(allQueued, allCommands, device),
        )
        localJob?.cancel()
        localJob = viewModelScope.launch {
            val view = queuedViewOffMain(decisions)
            val local = localNotesOffMain(recordings, decisions)
            _state.value = _state.value.copy(
                pendingView = view,
                local = local.filter { note ->
                    note.item.spaceId.isEmpty() || book.current == null ||
                        book.spaces.any { it.id == note.item.spaceId }
                },
            )
        }
    }

    private fun loadWatchNotes() {
        val started = pairing
        viewModelScope.launch {
            val waiting = withContext(Dispatchers.IO) { app.watchHandoff.unowned() }
            if (started == pairing) {
                _state.value = _state.value.copy(
                    unownedWatchNotes = if (_state.value.paired) waiting else emptyList(),
                )
            }
        }
    }

    fun claimWatchNote(id: String) {
        val to = app.accounts.claimTarget() ?: return
        viewModelScope.launch {
            if (app.watchHandoff.claim(id, to)) UploadWorker.enqueue(app)
            loadWatchNotes()
        }
    }

    fun discardWatchNote(id: String) {
        viewModelScope.launch {
            app.watchHandoff.discard(id)
            loadWatchNotes()
        }
    }

    fun claimStray(id: String) {
        val device = app.credentials.load()?.deviceId ?: return
        viewModelScope.launch {
            if (app.accountSync.claimStray(id, device)) UploadWorker.enqueue(app)
        }
    }

    fun discardStray(id: String) {
        val device = app.credentials.load()?.deviceId ?: return
        viewModelScope.launch { app.accountSync.discardStray(id, device) }
    }

    fun chooseForRecording(id: String, spaceId: String) {
        viewModelScope.launch {
            if (app.accountSync.chooseForRecording(id, spaceId)) UploadWorker.enqueue(app)
        }
    }

    fun chooseForCommand(id: String, spaceId: String) {
        viewModelScope.launch {
            if (app.accountSync.chooseForCommand(id, spaceId)) UploadWorker.enqueue(app)
        }
    }

    /** New spaces, or fewer: what is on screen follows, without waiting for each list to reload. */
    private fun applyBook(book: AccountBook) {
        val state = _state.value
        val readable = book.spaces.map { it.id }.toSet()
        fun seen(spaceId: String?) = spaceId == null || book.current == null || spaceId in readable
        val questions = state.openQuestions?.filter { seen(it.spaceId) }
        _state.value = state.copy(
            spaces = book.spaces,
            destination = book.destination,
            viewFilter = book.viewFilter,
            graphSpace = graphChoice(book.spaces, book.data.graphSpace),
            notes = state.notes.filter { seen(it.spaceId) },
            noteTotals = state.noteTotals.filterKeys { seen(it) },
            allNotes = state.allNotes.copy(
                page = state.allNotes.page.copy(items = state.allNotes.page.items.filter { seen(it.spaceId) }),
            ),
            written = state.written?.takeIf { seen(it.spaceId) },
            suggestions = state.suggestions?.filter { seen(it.spaceId) },
            entities = state.entities?.takeIf { seen(it.spaceId) },
            missions = state.missions.filter { seen(it.spaceId) },
            allMissions = state.allMissions?.filter { seen(it.spaceId) },
            review = state.review?.filter { seen(it.spaceId) },
            known = state.known?.filter { seen(it.spaceId) },
            graph = state.graph?.inSpaces { seen(it) },
            openQuestions = questions,
            openQuestionCount = questions?.size,
            searchHits = state.searchHits.filter { seen(it.spaceId) },
            notifications = state.notifications.filter { seen(it.spaceId) },
            open = state.open?.takeIf { seen(it.spaceId) },
            mission = state.mission?.takeIf { seen(it.mission.spaceId) },
            missionTimeline = if (seen(state.mission?.mission?.spaceId)) state.missionTimeline else emptyList(),
        )
    }

    fun chooseDestination(spaceId: String) = app.accounts.chooseDestination(spaceId)

    fun chooseViewFilter(spaceId: String?) {
        app.accounts.chooseViewFilter(spaceId)
        queryChanged()
        if (_state.value.allNotes.opened) reloadNotes()
    }

    /** Which space the graph shows, remembered on this phone; null is all of them. */
    fun chooseGraphSpace(spaceId: String?) {
        app.accounts.chooseGraphSpace(spaceId)
        _state.value = _state.value.copy(
            graphSpace = graphChoice(app.accounts.book.value.spaces, app.accounts.book.value.data.graphSpace),
            graph = null,
            graphLayout = emptyMap(),
        )
        loadGraph()
    }

    private var graphRequest = 0

    private fun targetNow(): CaptureTarget? = app.accounts.captureTarget(app.credentials.load()?.deviceId)

    /** For a capture starting now. Null, with the reason on screen, when nothing may be written. */
    fun captureTarget(): CaptureTarget? = targetNow().also {
        if (it == null) _state.value = _state.value.copy(error = NOWHERE_TO_WRITE)
    }

    /** What a request was scoped to, so its answer can be checked against what is true now. */
    private data class Scope(val ids: List<String>, val version: Long)

    /** `/v1/me`, applied, and what to ask about. Null when the pairing ended meanwhile. */
    private suspend fun syncedSpaces(client: BrainClient, started: Long): Scope? {
        val now = app.syncAccount(started, client) ?: return null
        return Scope(now.spaceIds, now.version)
    }

    /** False once the pairing or the membership has moved on: such an answer is not shown. */
    private fun current(started: Long, scope: Scope): Boolean = app.holds(started, scope.version)

    private data class HomeNotes(val pages: Map<String, NotesPage>) {
        val items = pages.values.flatMap { it.items }.newestNotesFirst()
        val totals = pages.mapValues { it.value.total }
        val source = if (pages.values.any { it.source == NotesSource.OLD_SERVER }) {
            NotesSource.OLD_SERVER
        } else {
            NotesSource.SERVER
        }
    }

    /**
     * Each space's own latest page, so narrowing to a quiet space does not show it empty just
     * because a busy one filled the page.
     */
    private suspend fun homeNotes(client: BrainClient, scope: Scope): HomeNotes =
        HomeNotes(scope.ids.associateWith { client.firstPage(NotesQuery(listOf(it))) })

    /**
     * Saved for offline reading, then shown; then the rows that were standing in step back, so
     * there is never a moment without. Only ever called inside [homeLatest].
     */
    private suspend fun showHomeNotes(client: BrainClient, started: Long, scope: Scope, home: HomeNotes) {
        val account = app.accounts.current
        val missing = mutableListOf<String>()
        if (account != null) {
            home.pages.forEach { (space, page) ->
                app.cacheIfCurrent(started, scope.version) {
                    missing += app.cache.putNoteItems(
                        account, space, page.items,
                        complete = page.nextCursor == null,
                        authoritative = page.source == NotesSource.SERVER,
                    )
                }
            }
        }
        if (!current(started, scope)) return
        _state.value = _state.value.copy(
            notes = home.items,
            noteTotals = home.totals,
            notesSource = home.source,
            fromCache = false,
            reached = true,
        )
        confirmListed(dao, commands, home.items)
        if (account != null && home.source == NotesSource.SERVER &&
            verifyOpened.due(SystemClock.elapsedRealtime())
        ) {
            val listed = home.items.map { it.id }.toSet()
            viewModelScope.launch {
                app.cache.forgetDeleted(account, listed) { client.note(it) }.forEach { leftThePhone(it, account) }
            }
        }
        // Gone from the list: ask before taking its audio and anything queued about it.
        if (missing.isNotEmpty()) {
            viewModelScope.launch {
                for (id in missing) {
                    val answer = runCatching { client.note(id) }.exceptionOrNull()
                    if (answer is BrainError && answer.status == 404 && current(started, scope)) {
                        leftThePhone(id, account)
                    }
                }
            }
        }
    }

    /** What was saved of the note list, or the voice list an earlier version saved. */
    private suspend fun savedNotes(): List<NoteListItem> {
        val saved = app.accounts.current?.let { app.cache.noteItems(it) }.orEmpty()
        return saved.ifEmpty { app.cache.notes().map { it.asNote() } }.newestNotesFirst()
    }

    /** Fill the screen from the local cache. Returns false when there is nothing remembered. */
    private suspend fun showCached(started: Long): Boolean {
        val notes = savedNotes()
        val missions = app.cache.missions()
        val notifications = app.cache.notifications()
        val unreadCount = app.cache.unreadCount()
        if (started != pairing ||
            (notes.isEmpty() && missions.isEmpty() && notifications.isEmpty())) return false
        _state.value = _state.value.copy(
            notes = if (notes.isEmpty()) _state.value.notes else notes,
            noteTotals = if (notes.isEmpty()) {
                _state.value.noteTotals
            } else {
                notes.groupingBy { it.spaceId }.eachCount()
            },
            missions = if (missions.isEmpty()) _state.value.missions else missions,
            notifications = if (notifications.isEmpty()) {
                _state.value.notifications
            } else {
                notifications
            },
            unreadCount = unreadCount,
            fromCache = true,
        )
        return true
    }

    // --- All notes ----------------------------------------------------------------------------

    fun openAllNotes() {
        if (!_state.value.allNotes.opened) reloadNotes()
    }

    fun searchNotes(text: String) {
        changeAll { it.copy(text = text) }
        queryChanged()
        notesDebounce?.cancel()
        notesDebounce = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            reloadNotes()
        }
    }

    fun filterNotesByKind(kind: String?) {
        changeAll { it.copy(kind = kind) }
        queryChanged()
        reloadNotes()
    }

    /** The pages shown answer another question now: no more of them, and no late answers. */
    private fun queryChanged() {
        notesRequest++
        changeAll { it.copy(page = it.page.copy(nextCursor = null), loadingMore = false, moreFailed = false) }
    }

    private fun changeAll(change: (AllNotes) -> AllNotes) {
        _state.value = _state.value.copy(allNotes = change(_state.value.allNotes))
    }

    private fun notesQuery(spaces: List<String>): NotesQuery {
        val all = _state.value.allNotes
        val filter = app.accounts.book.value.viewFilter
        return NotesQuery(spaces.filter { filter == null || it == filter }, all.kind, all.text)
    }

    fun reloadNotes(pulled: Boolean = false) {
        val started = pairing
        val request = ++notesRequest
        changeAll {
            it.copy(opened = true, loading = !pulled, refreshing = pulled, loadingMore = false, moreFailed = false)
        }
        viewModelScope.launch {
            var version: Long? = null
            val page = try {
                val client = app.client() ?: return@launch
                val scope = syncedSpaces(client, started) ?: return@launch
                version = scope.version
                val query = notesQuery(scope.ids)
                if (query.spaceIds.isEmpty()) NotesPage() else client.firstPage(query)
            } catch (error: Exception) {
                val details = app.accounts.current?.let { app.cache.noteDetails(it) }.orEmpty()
                offlinePage(savedNotes(), notesQuery(app.accounts.book.value.spaces.map { it.id })) { note ->
                    details[note.id]?.segments.orEmpty().joinToString("\n") { it.content }
                }
            }
            // A newer search, another pairing or a changed membership: this answer is nobody's.
            if (request != notesRequest || !app.holds(started, version)) return@launch
            changeAll { it.copy(page = page, loading = false, refreshing = false) }
            confirmListed(dao, commands, page.items)
        }
    }

    fun loadMoreNotes() {
        val all = _state.value.allNotes
        if (all.loading || all.loadingMore || all.page.nextCursor == null) return
        val started = pairing
        val request = notesRequest
        val version = app.accounts.version
        val client = app.client() ?: return
        changeAll { it.copy(loadingMore = true, moreFailed = false) }
        viewModelScope.launch {
            val spaces = app.accounts.book.value.spaces.map { it.id }
            client.moreNotes(notesQuery(spaces), all.page, dao, commands) { next ->
                val wanted = request == notesRequest && app.holds(started, version)
                if (wanted) {
                    changeAll {
                        it.copy(page = next ?: it.page, loadingMore = false, moreFailed = next == null)
                    }
                }
                wanted
            }
        }
    }

    // --- A written note -----------------------------------------------------------------------

    private fun knownNote(id: String): NoteListItem? =
        (_state.value.allNotes.page.items + _state.value.notes).firstOrNull { it.id == id }
            ?: _state.value.local.firstOrNull { it.item.id == id || it.rowId == id }?.item

    fun isWritten(id: String): Boolean = knownNote(id)?.kind == NOTE_KIND_TEXT

    /**
     * Counts what the note screen was asked to show. An answer for a note that has since been left
     * may still update the lists and the cache, but never the screen: it is another note's now.
     */
    private val noteRequests = RequestGuard()

    /**
     * The server no longer has it: out of the lists and off this phone, and off the screen when it
     * is still the note [request] opened.
     */
    private suspend fun noteIsGone(id: String, account: String?, request: Long, shownAs: String = id) {
        if (noteRequests.isCurrent(request)) {
            _state.value = _state.value.copy(
                goneNote = shownAs,
                open = null,
                written = null,
                writtenClaims = emptyList(),
                noteMissions = null,
                undo = null,
                openingNote = false,
            )
        }
        leftThePhone(id, account)
    }

    /** Off the screens, the database and the cache directory. The server no longer has it. */
    private suspend fun leftThePhone(id: String, account: String?) {
        val state = _state.value
        val spaceId = (state.notes + state.allNotes.page.items).firstOrNull { it.id == id }?.spaceId
        // A refresh already under way was asked before this and must not put it back.
        homeLatest.publish(homeLatest.begin()) {}
        val graph = state.graph?.let { graph ->
            graph.copy(
                nodes = graph.nodes.filterNot { it.id == id },
                edges = graph.edges.filterNot { it.source == id || it.target == id },
            )
        }
        _state.value = state.copy(
            notes = state.notes.filterNot { it.id == id },
            noteTotals = if (spaceId == null || state.notes.none { it.id == id }) {
                state.noteTotals
            } else {
                state.noteTotals + (spaceId to ((state.noteTotals[spaceId] ?: 1) - 1))
            },
            allNotes = state.allNotes.copy(
                page = state.allNotes.page.copy(
                    items = state.allNotes.page.items.filterNot { it.id == id },
                    total = state.allNotes.page.total - state.allNotes.page.items.count { it.id == id },
                ),
            ),
            suggestions = state.suggestions?.filterNot { it.evidenceId == id },
            searchHits = state.searchHits.filterNot { it.evidenceId == id },
            graph = graph,
            graphLayout = state.graphLayout - id,
            mission = state.mission?.let { snapshot ->
                snapshot.copy(
                    linkedNotes = snapshot.linkedNotes?.filterNot { it.evidenceId == id },
                    suggestedNotes = snapshot.suggestedNotes.filterNot { it.evidenceId == id },
                )
            },
            notifications = emptyList(),
            unreadCount = 0,
            deletable = state.deletable?.takeIf { it.first != id },
        )
        File(app.cacheDir, "playback-$id").delete()
        // Any of them may quote the note.
        app.notifier.cancelAll()
        eraseFromPhone(id, dao, commands, app.cache, account)
        loadInbox()
    }

    /** Ask again about the open written note while the server is still processing it. */
    suspend fun checkProcessed(id: String): Asked {
        val started = pairing
        val version = app.accounts.version
        val open = _state.value.written
        if (open == null || open.id != id || open.segments.isNotEmpty()) return Asked.DONE
        val client = app.client() ?: return Asked.UNREACHED
        val detail = runCatching { client.note(id) }.getOrElse {
            if (it is kotlinx.coroutines.CancellationException) throw it
            return askedWithout(it)
        }
        if (!app.holds(started, version)) return Asked.DONE
        val account = app.accounts.current
        account?.let { app.cacheIfCurrent(started, version) { app.cache.putNoteDetail(it, detail) } }
        if (!app.holds(started, version) || _state.value.written?.id != id) return Asked.DONE
        _state.value = _state.value.copy(written = detail)
        if (detail.segments.isEmpty()) return Asked.NOT_YET
        // The list rows: the preview is the server's, so the row is read from its list.
        val row = runCatching { client.firstPage(NotesQuery(listOf(detail.spaceId))) }
            .getOrNull()?.items?.firstOrNull { it.id == id }
        if (row != null && app.holds(started, version)) {
            val state = _state.value
            _state.value = state.copy(
                notes = state.notes.map { if (it.id == id) row else it },
                allNotes = state.allNotes.copy(
                    page = state.allNotes.page.copy(items = state.allNotes.page.items.map { if (it.id == id) row else it }),
                ),
            )
        }
        refresh()
        return Asked.DONE
    }

    private fun openWritten(id: String, request: Long) {
        val started = pairing
        viewModelScope.launch {
            val own = _state.value.local.firstOrNull { it.item.id == id || it.rowId == id }
                ?.takeIf { it.item.kind == NOTE_KIND_TEXT }
            val account = app.accounts.current
            val saved = account?.let { app.cache.noteDetails(it)[id] }
            val shown = saved ?: own?.asDetail()
            if (started != pairing || !noteRequests.isCurrent(request)) return@launch
            _state.value = _state.value.copy(
                written = shown, writtenClaims = emptyList(), open = null, openingNote = shown == null,
            )
            if (own == null || own.sent) loadNoteMissions(shown?.id ?: id) else closeNoteMissions()
            val client = app.client()
            val version = app.accounts.version
            if (client == null || (own != null && !own.sent)) {
                _state.value = _state.value.copy(openingNote = false)
                return@launch
            }
            runCatching { client.note(id) }
                .onSuccess { detail ->
                    if (!app.holds(started, version)) return@onSuccess
                    account?.let { app.cacheIfCurrent(started, version) { app.cache.putNoteDetail(it, detail) } }
                    if (!app.holds(started, version) || !noteRequests.isCurrent(request)) return@onSuccess
                    _state.value = _state.value.copy(written = detail, openingNote = false, error = null)
                    val claims = runCatching { client.beliefGraph(listOf(detail.spaceId), 500).claimsOn(detail.id) }
                    if (app.holds(started, version) && noteRequests.isCurrent(request)) {
                        _state.value = _state.value.copy(writtenClaims = claims.getOrDefault(emptyList()))
                    }
                }
                .onFailure {
                    if (started != pairing) return@onFailure
                    // Deleted before it was ever listed: nothing to stand in for any more.
                    // A server without /v1/notes says 404 for a note it does have.
                    val oldServer = own != null && _state.value.notesSource == NotesSource.OLD_SERVER
                    if (it is BrainError && it.status == 404 && !oldServer) {
                        // The screen goes by the route's own id, which for a note just sent is the row's.
                        noteIsGone(shown?.id ?: id, account, request, shownAs = id)
                        return@onFailure
                    }
                    if (!noteRequests.isCurrent(request)) return@onFailure
                    _state.value = _state.value.copy(
                        openingNote = false,
                        error = if (shown == null) {
                            "This note has not been opened on this phone before, so there is " +
                                "nothing to show without a connection."
                        } else {
                            _state.value.error
                        },
                    )
                }
        }
    }

    private suspend fun cacheIfCurrent(started: Long, write: suspend () -> Unit) =
        app.cacheIfCurrent(started, write = write)

    /**
     * A pairing QR waiting to be confirmed. Here so it survives a rotation, and nowhere that
     * is written to disk: the code is a secret.
     */
    var scannedPairing by mutableStateOf<PairingQr?>(null)
        private set

    fun scanned(qr: PairingQr?) {
        scannedPairing = qr
    }

    /**
     * Pair this phone with a Brain Server (spec §7.5).
     *
     * The code is single-use and short-lived, so the failure people will actually hit is a
     * mistyped or expired one — and the message has to say which, because "not valid" sends
     * someone to re-read a code that was correct ten minutes ago.
     */
    fun pair(baseUrl: String, code: String, deviceName: String) {
        val started = pairing
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(loading = true, error = null)
            try {
                app.deviceAuth.pair(baseUrl, code, deviceName.ifBlank { "Phone" }) {
                    app.forgetPreviousPairing()
                }
                // Proves the whole exchange rather than just the enrollment: this is the first
                // request that uses a device token, and if it fails the pairing is worthless.
                val client = app.client()!!
                app.syncAccount(started, client) ?: return@launch
                _state.value = _state.value.copy(paired = true, loading = false)
                applyBook(app.accounts.book.value)
                publishQueues()
                refresh()
                InboxWorker.schedule(app)
                UploadWorker.enqueue(app)
            } catch (error: Exception) {
                if (started != pairing) return@launch
                app.invalidatePairing()
                app.deviceAuth.unpair()
                _state.value = _state.value.copy(
                    paired = false,
                    loading = false,
                    error = error.message
                        ?: "That did not work. Check the address and ask for a new code.",
                )
            }
        }
    }

    /**
     * Unpair this phone.
     *
     * The device row on the server is deliberately left alone — see `DeviceAuth.unpair`. Unsent
     * work is kept, keyed to the account that made it: hidden from whoever pairs next, and sent
     * only when that same person pairs again.
     */
    fun unpair() {
        app.invalidatePairing()
        app.deviceAuth.unpair()
        InboxWorker.cancel(app)
        // Nothing of the previous person is left readable on this device (§19.5).
        app.notifier.cancelAll()
        app.deletePlaybackFiles()
        sharedDraft = null
        localJob?.cancel()
        val sent = allCommands.filter { it.state == PendingCommand.STATE_SENT }
        viewModelScope.launch {
            app.clearPairingCache()
            sent.forEach { commands.delete(it.clientCommandId) }
        }
        scannedPairing = null
        _state.value = NotesState(paired = false)
    }

    /**
     * Ask the server what it has — and, when a person asked, send what this phone is holding.
     *
     * Pulling down means "sync now". It used to mean "re-read the list", which left the only way
     * to drain the outbox in WorkManager's hands: a worker that failed while offline waits out a
     * doubling backoff, and `ExistingWorkPolicy.KEEP` drops any request to try sooner. So coming
     * back into signal could leave a recording and a correction sitting there, with the gesture
     * that should fix it doing nothing at all.
     *
     * [userInitiated] also decides whether a failure is worth reporting: an automatic refresh
     * that failed in a tunnel is not news, and saying so trains people to ignore the message
     * that matters.
     */
    fun refresh(userInitiated: Boolean = false) {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            if (started != pairing) return@launch
            if (userInitiated) _state.value = _state.value.copy(refreshing = true, error = null)
            var failureTicket = homeLatest.begin()
            try {
                val scope = syncedSpaces(client, started) ?: return@launch
                val spaces = scope.ids
                if (spaces.isEmpty()) return@launch
                loadWatchNotes()
                val ticket = homeLatest.begin()
                failureTicket = ticket
                val home = homeNotes(client, scope)
                // Best-effort. Without missions a line still cannot be cited anywhere, but the
                // notes themselves are the reason this screen exists.
                val missions = runCatching { client.listMissions(spaces).items }.getOrDefault(
                    _state.value.missions,
                )
                if (started != pairing) return@launch
                // Access changed while this was in flight: ask again rather than show it.
                if (!current(started, scope)) {
                    refresh(userInitiated)
                    return@launch
                }
                // False when a refresh that started later has already been published.
                homeLatest.publish(ticket) {
                    // §17.1 — remembered so the next launch, or the next tunnel, has something
                    // to show and something to correct.
                    app.cacheIfCurrent(started, scope.version) { app.cache.putMissions(missions) }
                    if (!current(started, scope)) return@publish
                    _state.value = _state.value.copy(paired = true, missions = missions, error = null)
                    showHomeNotes(client, started, scope, home)
                }
                if (started != pairing) return@launch

                loadInbox()
                // The home screen counts what needs the person, so the review queue is read with
                // every refresh. Quietly: a failure here is not worth a message over the notes,
                // and a count that stays unknown is shown as unknown rather than as zero.
                runCatching { client.reviewQueue(spaces).items }.onSuccess { queue ->
                    if (current(started, scope)) _state.value = _state.value.copy(review = queue)
                }
                runCatching { client.allOpenLoops(spaces) }.onSuccess { loops ->
                    if (current(started, scope)) {
                        _state.value = _state.value.copy(
                            openQuestions = orderOpenQuestions(loops.map { it.toOpenQuestion() }),
                            openQuestionCount = loops.size,
                        )
                    }
                }
                loadSuggestions()
                if (userInitiated) sendWhatIsWaiting(started)
            } catch (error: Exception) {
                if (started != pairing) return@launch
                // A refresh that started later and got through is not undone by this one.
                homeLatest.unlessSuperseded(failureTicket) {
                    showCached(started)
                    if (started != pairing) return@unlessSuperseded
                    // Offline is the normal case, not an error worth shouting about: the queue
                    // is still visible and still growing.
                    _state.value = _state.value.copy(
                        reached = false,
                        error = if (userInitiated) {
                            error.message ?: "Could not reach the Brain Server."
                        } else {
                            null
                        },
                    )
                }
            } finally {
                if (started == pairing) {
                    _state.value = _state.value.copy(
                        refreshing = if (userInitiated) false else _state.value.refreshing,
                        settled = true,
                    )
                }
            }
        }
    }

    /**
     * Send everything this phone is holding, now.
     *
     * Recordings before decisions: a citation of a transcript is a claim about evidence the
     * server has to have already. Both drains are no-ops when their queue is empty.
     */
    private suspend fun sendWhatIsWaiting(started: Long) {
        val uploads = app.uploader.drain()
        if (started != pairing) return
        val commands = app.commands.drain()
        if (started != pairing) return

        val sent = uploads.sent + commands.sent
        val stuck = uploads.deferred + commands.deferred

        _state.value = _state.value.copy(
            message = when {
                sent > 0 && stuck == 0 -> "Sent $sent to the brain."
                sent > 0 -> "Sent $sent. $stuck still waiting."
                stuck > 0 -> "Could not send $stuck. It will keep trying."
                else -> _state.value.message
            },
        )
        // Anything that did not go out gets a scheduled retry, so it does not depend on someone
        // pulling down again.
        if (stuck > 0) UploadWorker.enqueue(app)
        if (sent > 0) {
            runCatching {
                val client = app.client() ?: return@runCatching
                val scope = syncedSpaces(client, started) ?: return@runCatching
                val ticket = homeLatest.begin()
                val home = homeNotes(client, scope)
                if (current(started, scope)) {
                    homeLatest.publish(ticket) { showHomeNotes(client, started, scope, home) }
                }
            }
        }
    }

    // --- The inbox (§5.1) -----------------------------------------------------------------

    /**
     * Read the inbox.
     *
     * The plain list, not `?undelivered=true`: opening a screen is not being interrupted, and
     * asking for the undelivered ones here would mark them delivered and rob the background
     * poll of the only thing that stops it buzzing about news the person already read.
     */
    fun loadInbox() {
        val started = pairing
        val client = app.client() ?: return
        val version = app.accounts.version
        viewModelScope.launch {
            runCatching { client.notifications(all = true) }
                .onSuccess { listed ->
                    if (started != pairing) return@onSuccess
                    val readable = app.accounts.book.value.spaces.map { it.id }.toSet()
                    val items = listed.items.filter { it.spaceId == null || it.spaceId in readable }
                    app.cacheIfCurrent(started, version) { app.cache.putNotifications(items) }
                    if (!app.holds(started, version)) return@onSuccess
                    _state.value = _state.value.copy(
                        notifications = items,
                        unreadCount = listed.unreadCount,
                    )
                }
                .onFailure {
                    if (started != pairing) return@onFailure
                    // Whatever this phone remembers is better than an empty screen (§17.1).
                    val notifications = app.cache.notifications()
                    val unreadCount = app.cache.unreadCount()
                    if (started != pairing) return@onFailure
                    _state.value = _state.value.copy(
                        notifications = notifications,
                        unreadCount = unreadCount,
                    )
                }
        }
    }

    /** Mark specific notifications read, or all of them when [ids] is null. */
    fun markRead(ids: List<String>? = null) {
        val started = pairing
        viewModelScope.launch {
            if (started != pairing) return@launch
            // Locally first, so the badge clears under the person's thumb rather than after a
            // round trip. The next refresh reconciles with the server's answer.
            cacheIfCurrent(started) { app.cache.markRead(ids) }
            if (started != pairing) return@launch
            val notifications = app.cache.notifications()
            val unreadCount = app.cache.unreadCount()
            if (started != pairing) return@launch
            _state.value = _state.value.copy(
                notifications = notifications,
                unreadCount = unreadCount,
            )
            val client = app.client() ?: return@launch
            runCatching { client.markNotificationsRead(ids) }
                .onSuccess {
                    if (started == pairing) {
                        _state.value = _state.value.copy(unreadCount = it.unreadCount)
                    }
                }
        }
    }

    fun loadPreferences() {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            runCatching { client.attentionPreferences() }
                .onSuccess {
                    if (started == pairing) _state.value = _state.value.copy(preferences = it)
                }
        }
    }

    fun savePreferences(preferences: AttentionPreferences) {
        val started = pairing
        val client = app.client() ?: return
        // Shown immediately: the switches are the person's statement, and a settings screen
        // that snaps back while a request is in flight reads as the setting not having taken.
        _state.value = _state.value.copy(preferences = preferences)
        viewModelScope.launch {
            runCatching { client.updateAttentionPreferences(preferences) }
                .onSuccess {
                    if (started == pairing) _state.value = _state.value.copy(preferences = it)
                }
                .onFailure {
                    if (started != pairing) return@onFailure
                    _state.value = _state.value.copy(
                        error = it.message ?: "That setting did not reach the brain.",
                    )
                }
        }
    }

    fun loadDevices() {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            runCatching { client.devices() }
                .onSuccess {
                    if (started == pairing) _state.value = _state.value.copy(devices = it.items)
                }
        }
    }

    /**
     * Revoke another device.
     *
     * Revoking *this* one is not offered here — it would be a "sign out" that cannot be undone
     * from the phone in your hand. Unpairing is the local action; revoking is what you do about
     * a device you no longer have.
     */
    fun revokeDevice(deviceId: String) {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            runCatching { client.revokeDevice(deviceId) }
                .onSuccess {
                    if (started != pairing) return@onSuccess
                    loadDevices()
                    _state.value = _state.value.copy(message = "That device can no longer connect.")
                }
                .onFailure {
                    if (started != pairing) return@onFailure
                    _state.value = _state.value.copy(error = it.message ?: "Could not revoke it.")
                }
        }
    }

    // --- One note -------------------------------------------------------------------------

    /**
     * Open one note.
     *
     * The cache answers first and the server second, rather than the other way round. This used
     * to be a bare network call, which meant that with no signal a note could not be opened at
     * all — and the whole point of queueing corrections and citations is that a person can make
     * them from exactly that screen, on exactly that train.
     *
     * When both answer, the server wins. When only the cache does, the screen says so.
     */
    fun open(evidenceId: String) {
        val request = noteRequests.next()
        _state.value = _state.value.copy(goneNote = null)
        if (isWritten(evidenceId)) {
            openWritten(evidenceId, request)
            return
        }
        val started = pairing
        _state.value = _state.value.copy(written = null)
        viewModelScope.launch {
            val account = app.accounts.current
            // A read note may be older than anything on screen: the cache still knows it.
            val item = knownNote(evidenceId)
                ?: account?.let { app.cache.noteItems(it).firstOrNull { saved -> saved.id == evidenceId } }
            if (started != pairing || !noteRequests.isCurrent(request)) return@launch
            if (item?.kind == NOTE_KIND_TEXT) {
                openWritten(evidenceId, request)
                return@launch
            }
            if (_state.value.local.none { it.rowId == evidenceId && !it.sent }) {
                loadNoteMissions(evidenceId)
            } else {
                closeNoteMissions()
            }
            val note = item?.asVoiceNote()
            val cached = app.cache.transcript(evidenceId)
            if (started != pairing || !noteRequests.isCurrent(request)) return@launch
            if (cached != null && note != null) {
                val waiting = withQueued(cached, evidenceId, commands.all().filter { it.accountId == account })
                if (started != pairing || !noteRequests.isCurrent(request)) return@launch
                _state.value = _state.value.copy(
                    open = detailOf(note, waiting),
                    openingNote = false,
                    error = null,
                )
            } else {
                // Nothing to show yet, and saying so beats a blank screen that looks broken.
                _state.value = _state.value.copy(open = null, openingNote = true)
            }

            val client = app.client()
            if (client == null) {
                _state.value = _state.value.copy(openingNote = false)
                return@launch
            }
            runCatching { client.voiceNote(evidenceId) }
                .onSuccess { answer ->
                    if (started != pairing) return@onSuccess
                    // What is still waiting to be sent is not in the answer yet.
                    val it = answer.copy(
                        transcript = withQueued(
                            answer.transcript,
                            evidenceId,
                            commands.all().filter { command -> command.accountId == account },
                        ),
                    )
                    cacheIfCurrent(started) {
                        // The row first: a transcript no row holds is pruned.
                        account?.let { owner -> app.cache.putOpened(owner, item ?: it.asNote()) }
                        app.cache.putTranscript(it)
                    }
                    if (started != pairing || !noteRequests.isCurrent(request)) return@onSuccess
                    _state.value = _state.value.copy(open = it, openingNote = false, error = null)
                }
                .onFailure {
                    if (started != pairing) return@onFailure
                    // Not a recording: something written, reached from a link that did not say.
                    if (it is BrainError && it.status == 404 && note == null) {
                        openWritten(evidenceId, request)
                        return@onFailure
                    }
                    if (it is BrainError && it.status == 404) {
                        noteIsGone(evidenceId, account, request)
                        return@onFailure
                    }
                    if (!noteRequests.isCurrent(request)) return@onFailure
                    // Offline with nothing remembered is the only case worth reporting: a note
                    // this phone has opened before is on the screen already.
                    _state.value = _state.value.copy(
                        openingNote = false,
                        error = if (cached == null) {
                            "This note has not been opened on this phone before, so there is " +
                                "nothing to show without a connection."
                        } else {
                            _state.value.error
                        },
                    )
                }
        }
    }

    private fun AudioEvidenceDetail.asNote() = NoteListItem(
        id = id,
        spaceId = spaceId,
        kind = NOTE_KIND_AUDIO,
        title = title,
        capturedAt = createdAt.orEmpty(),
        createdAt = createdAt,
        ingestState = ingestState,
        durationMs = durationMs,
        transcriptEditedAt = transcriptEditedAt,
    )

    /** A list row plus a remembered transcript, in the shape the detail screen expects. */
    private fun detailOf(note: AudioEvidence, transcript: List<TranscriptSegment>) =
        AudioEvidenceDetail(
            id = note.id,
            spaceId = note.spaceId,
            title = note.title,
            ingestState = note.ingestState,
            ingestError = note.ingestError,
            durationMs = note.durationMs,
            language = note.language,
            speakerCount = note.speakerCount,
            transcriptConfidence = note.transcriptConfidence,
            transcriptEditedAt = note.transcriptEditedAt,
            createdAt = note.createdAt,
            transcript = transcript,
        )

    fun closeDetail() {
        noteRequests.next()
        _state.value = _state.value.copy(open = null, written = null, openingNote = false, namingVoices = null)
        closeNoteMissions()
    }

    /**
     * Save a pass of transcript corrections (spec §3.9, §17.3).
     *
     * Queued first, sent second — the same ordering a recording gets, and for the same reason.
     * §17.3 requires this to work with the server unreachable, and the only way to guarantee
     * that is for the path never to depend on reaching it. The drain that follows is an
     * optimisation for the common case where there *is* signal, not the mechanism.
     *
     * Doing it in this order also survives the nastiest failure: a request that arrived and
     * whose response was lost. The row already holds its `client_command_id`, so the retry is
     * recognised as the same command and returns the first result (§10.4) rather than
     * correcting the same line twice.
     *
     * Only the lines that actually changed are sent; the rule is `transcriptPatches` in :core,
     * so what the screen counts and what the request carries cannot disagree.
     */
    fun saveTranscript(evidenceId: String, edits: Map<String, TranscriptEdit>) {
        val detail = _state.value.open ?: return
        val patches = transcriptPatches(detail.transcript, edits)
        if (patches.isEmpty()) return
        viewModelScope.launch {
            val done = correct(detail, listOf(patches)) ?: return@launch
            _state.value = _state.value.copy(
                message = done.message,
                error = done.refused ?: _state.value.error,
            )
        }
    }

    fun askVoices(evidenceId: String, focus: String? = null) {
        _state.value = _state.value.copy(namingVoices = VoiceNaming(evidenceId, focus))
    }

    fun closeVoices() {
        if (_state.value.namingVoices?.busy != true) _state.value = _state.value.copy(namingVoices = null)
    }

    /** The same correction as any other, for every line of each voice renamed. */
    fun saveVoices(names: Map<String, String>) {
        val asked = _state.value.namingVoices?.takeUnless { it.busy } ?: return
        val detail = _state.value.open?.takeIf { it.id == asked.evidenceId } ?: return
        val batches = namingPatches(detail.transcript, names)
        if (batches.isEmpty()) return
        val started = pairing
        _state.value = _state.value.copy(namingVoices = asked.copy(busy = true, error = null))
        viewModelScope.launch {
            val done = try {
                correct(detail, batches) ?: return@launch
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Corrected(refused = error.message ?: "The names could not be saved.")
            }
            if (started != pairing) return@launch
            // Still asked about the same note: the person may have left it meanwhile.
            val open = _state.value.namingVoices?.takeIf { it.evidenceId == asked.evidenceId }
            _state.value = _state.value.copy(
                savingTranscript = false,
                namingVoices = if (done.refused == null) null else open?.copy(busy = false, error = done.refused),
                message = done.message,
            )
        }
    }

    private class Corrected(val message: String? = null, val refused: String? = null)

    /** Null when the phone was paired again meanwhile. */
    private suspend fun correct(detail: AudioEvidenceDetail, batches: List<List<TranscriptPatch>>): Corrected? {
        val started = pairing
        val account = app.accounts.current
        val evidenceId = detail.id

        _state.value = _state.value.copy(savingTranscript = true, error = null)

        val mine = batches.map {
            transcriptCorrectionCommand(detail.spaceId, evidenceId, it).copy(accountId = account)
        }
        mine.forEach { commands.insert(it) }
        // Show the person their own edit immediately. Without this a line they just fixed
        // still reads the way the machine heard it until the phone finds signal, which is
        // indistinguishable from the edit having been thrown away.
        cacheIfCurrent(started) { batches.forEach { app.cache.applyCorrectionLocally(evidenceId, it) } }
        if (started != pairing) return null

        app.commands.drain()
        if (started != pairing) return null
        val queued = commands.all().filter { it.accountId == account }
        val ids = mine.map { it.clientCommandId }.toSet()
        val waiting = queued.any { it.clientCommandId in ids && it.state == PendingCommand.STATE_PENDING }
        // A correction made with no signal used to have nothing scheduled to send it: only
        // recording enqueued a worker, so a person who corrected a transcript and did not
        // then record anything waited until the next cold start.
        if (waiting) UploadWorker.enqueue(app)
        val refused = queued.firstOrNull { it.clientCommandId in ids && it.state == PendingCommand.STATE_REFUSED }
            ?.let { it.refusedReason ?: "The brain refused that." }

        // The server decides which lines count as corrected and which went back to the
        // model's own words, so its answer replaces the local one as soon as there is one.
        val fresh = runCatching { app.client()?.voiceNote(evidenceId) }.getOrNull()
        if (started != pairing) return null
        // With no answer, what was shown before plus whatever of this was not refused.
        val local = batches.zip(mine)
            .filter { (_, command) -> queued.none { it.clientCommandId == command.clientCommandId && it.state == PendingCommand.STATE_REFUSED } }
            .fold(detail.transcript) { lines, (patches, _) -> applyCorrection(lines, patches) }
        val base = fresh ?: detail.copy(transcript = local)
        val shown = base.copy(transcript = withQueued(base.transcript, evidenceId, queued))
        cacheIfCurrent(started) { app.cache.putTranscript(shown) }
        if (started != pairing) return null

        // Only a server with ADR 0028 takes a correction to the claims made from the old words.
        val checksClaims = refused == null && !waiting && rereadSupported()
        if (started != pairing) return null

        _state.value = _state.value.copy(
            // Only over the same note: the person may have opened another while this was sent.
            open = _state.value.open?.let { if (it.id == evidenceId) shown else it },
            savingTranscript = false,
        )
        if (refused == null && !waiting) refresh()
        return Corrected(
            message = when {
                refused != null -> null
                waiting -> "Saved on this phone. It will reach the brain when there is signal."
                checksClaims -> "Corrected. Any proposals made from it are being refreshed."
                else -> "Corrected."
            },
            refused = refused,
        )
    }

    /**
     * Turn a line of a transcript into a proposed claim (§3.4, §11.3, §17.3).
     *
     * This is the step that gets something said out loud into a mission's context pack: a pack
     * is compiled from claims and the evidence they cite, so a recording nobody cites stays
     * searchable and is never part of what an agent is told.
     *
     * Queued like a correction, and for the same reason — someone reviewing a recording on a
     * train is exactly the person this is for. It lands as `proposed` whenever it arrives, and
     * waits in the review queue for this person to accept it (§3.4).
     */
    fun cite(line: TranscriptSegment, statement: String, missionId: String?, claimType: String) {
        val detail = _state.value.open ?: return
        val started = pairing
        val account = app.accounts.current

        viewModelScope.launch {
            commands.insert(
                claimProposalCommand(
                    spaceId = detail.spaceId,
                    statement = statement,
                    claimType = claimType,
                    missionId = missionId,
                    evidenceId = detail.id,
                    segmentId = line.id,
                    excerpt = line.content,
                ).copy(accountId = account),
            )

            val result = app.commands.drain()
            if (started != pairing) return@launch
            if (result.deferred > 0) UploadWorker.enqueue(app)
            _state.value = _state.value.copy(
                message = when {
                    result.sent > 0 -> "Proposed. Accept it in review and it joins the context pack."
                    result.refused > 0 -> null
                    else -> "Queued on this phone. It will be proposed when there is signal."
                },
                error = if (result.refused > 0) {
                    _state.value.queuedCommands.firstOrNull { it.refusedReason != null }
                        ?.refusedReason
                        ?: "That claim was refused."
                } else {
                    null
                },
            )
        }
    }

    /**
     * Save a typed note (§11.2, §17.3). Queued first, like a recording, so it is kept with no
     * signal.
     *
     * [onResult] is called exactly once: with null when the note is on disk, or with the reason
     * it is not. The editor waits for it before closing — closing first discarded the text while
     * the write was in flight — and stays open, text intact, on any failure.
     */
    fun writeNote(
        title: String,
        text: String,
        mission: Pair<String, String>? = null,
        onResult: (error: String?) -> Unit,
    ) {
        // From a mission the space is the mission's own; the picker is not consulted.
        val to = if (mission == null) targetNow() else missionCaptureTarget(mission.first, mission.second)
        val started = pairing
        when {
            to == null -> {
                onResult(if (mission == null) NOWHERE_TO_WRITE else CANNOT_WRITE_MISSION)
                return
            }
            text.isBlank() -> {
                onResult("There is nothing to save.")
                return
            }
        }
        viewModelScope.launch {
            val stored = runCatching {
                commands.insert(textCaptureCommand(to!!.spaceId, text, title, to.missionId).copy(accountId = to.accountId))
            }
            stored.exceptionOrNull()?.let {
                onResult("Could not save the note on this phone: ${it.message ?: "storage error"}")
                return@launch
            }
            onResult(null)
            if (to!!.spaceId.isEmpty() && !isUnresolvedOwner(to.accountId)) {
                _state.value = _state.value.copy(message = "Saved on this phone. Choose where to save it so it can be sent.")
                return@launch
            }

            // Sending is the optimisation, not the promise: the note is already kept.
            val result = runCatching { app.commands.drain() }.getOrNull()
            if (started != pairing) return@launch
            if (result == null || result.deferred > 0) UploadWorker.enqueue(app)
            _state.value = _state.value.copy(
                message = when {
                    result == null -> "Saved on this phone. It will reach the brain when there is signal."
                    result.refused > 0 -> null
                    result.sent > 0 -> "Saved to the brain."
                    else -> "Saved on this phone. It will reach the brain when there is signal."
                },
                error = if (result != null && result.refused > 0) {
                    "The brain refused that note."
                } else {
                    null
                },
            )
            if (mission != null && result != null && result.sent > 0) openMission(mission.first, keepError = true)
        }
    }

    // --- Review (§3.4) ---------------------------------------------------------------------

    /**
     * Read the claims waiting on this person.
     *
     * Not cached. A review list remembered from yesterday would offer to accept claims that
     * someone has since withdrawn on another device, and the decision would then be refused on
     * arrival. Without signal the screen says so; decisions already queued stay visible.
     */
    fun loadReview() = loadReview(keepError = false)

    /**
     * [keepError] is for the reload that follows a decision. A refusal is the one message the
     * person must see, and a reload that cleared it erased the server's answer before anyone
     * could read it.
     */
    private fun loadReview(keepError: Boolean) {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(loadingReview = true)
            try {
                val scope = syncedSpaces(client, started) ?: return@launch
                val spaces = scope.ids
                val queue = if (spaces.isEmpty()) emptyList() else client.reviewQueue(spaces).items
                if (started != pairing) return@launch
                if (!current(started, scope)) {
                    _state.value = _state.value.copy(loadingReview = false)
                    return@launch
                }
                _state.value = _state.value.copy(
                    review = queue,
                    loadingReview = false,
                    error = if (keepError) _state.value.error else null,
                )
            } catch (error: Exception) {
                if (started != pairing) return@launch
                _state.value = _state.value.copy(
                    loadingReview = false,
                    error = error.message ?: "Could not reach the Brain Server.",
                )
            }
        }
    }

    /**
     * Accept a claim, or confirm that one in doubt still holds (§3.4, ADR 0012).
     *
     * A person's decision, which is the only kind the server takes (ADR 0023). With no evidence
     * attached it goes as the person's own assertion, and the screen has already said so. It names
     * the version the person was shown (ADR 0028).
     */
    fun acceptClaim(claim: ReviewClaim, replaceOld: Boolean = false) {
        decide(
            claim.acceptCommand(replaceOld),
            sent = when {
                claim.inDoubt -> "Marked as still holding."
                claim.correctionOf == null -> "Accepted."
                replaceOld -> "Accepted. It replaced the old one."
                else -> "Accepted. Both are kept, and the older one is marked for a second look."
            },
        )
    }

    // --- Corrected notes (ADR 0028) -----------------------------------------------------------

    /** Asked until the server has said yes once; an older one is simply not offered anything. */
    private suspend fun rereadSupported(): Boolean {
        if (_state.value.reread.supported) return true
        val started = pairing
        val client = app.client() ?: return false
        val supported = runCatching { client.supportsRereadCorrected() }.getOrDefault(false)
        if (started != pairing) return false
        if (supported) _state.value = _state.value.copy(reread = _state.value.reread.copy(supported = true))
        return supported
    }

    fun loadRereadSupport() {
        viewModelScope.launch { rereadSupported() }
    }

    fun rereadCorrected(spaceId: String) {
        val started = pairing
        val client = app.client() ?: return
        if (_state.value.reread.running != null) return
        _state.value = _state.value.copy(
            reread = _state.value.reread.copy(running = spaceId, reportFor = null, report = null),
        )
        viewModelScope.launch {
            val run = rereadWhileMore {
                check(started == pairing) { "this phone was paired again" }
                client.rereadCorrected(spaceId, UUID.randomUUID().toString())
            }
            if (started != pairing) return@launch
            _state.value = _state.value.copy(
                reread = _state.value.reread.copy(running = null, reportFor = spaceId, report = run.summary()),
            )
            refresh()
        }
    }

    /** Withdraw a claim. What rested on it is flagged for re-reading, never withdrawn with it. */
    fun withdrawClaim(claim: ReviewClaim) {
        decide(
            claimRetractCommand(claim.spaceId, claim.id, "Reviewed and rejected"),
            sent = "Withdrawn. Anything that rested on it is marked for re-reading.",
        )
    }

    /**
     * What the brain believes now: the claims this person accepted and has not taken back.
     *
     * Not cached, for the same reason as the review queue: a list remembered from yesterday
     * would offer to withdraw what was already withdrawn on another device.
     */
    // --- Search (§12.1) ----------------------------------------------------------------------

    /**
     * Search what this person has captured. Online only: the phone keeps no index, and a
     * search that quietly answered from a partial local copy would read as "not in my notes".
     */
    fun search(query: String) {
        val started = pairing
        val client = app.client() ?: return
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(searchQuery = trimmed, searching = true, error = null)
            try {
                val scope = syncedSpaces(client, started) ?: return@launch
                val spaces = scope.ids
                val response = if (spaces.isEmpty()) null else client.search(trimmed, spaces)
                // A slow answer to an older query must not replace the newer one's.
                if (started != pairing || _state.value.searchQuery != trimmed) return@launch
                if (!current(started, scope)) {
                    _state.value = _state.value.copy(searching = false)
                    return@launch
                }
                _state.value = _state.value.copy(
                    searchHits = response?.hits ?: emptyList(),
                    searchDegraded = response?.degraded ?: emptyList(),
                    searching = false,
                    searched = true,
                )
            } catch (error: Exception) {
                if (started != pairing || _state.value.searchQuery != trimmed) return@launch
                _state.value = _state.value.copy(
                    searching = false,
                    error = error.message ?: "Could not reach the Brain Server.",
                )
            }
        }
    }

    // --- Shared from another app -------------------------------------------------------------

    /**
     * Text another app shared, waiting for the editor to open. Taken once, so a rotation does
     * not refill an editor the person has already changed (the editor keeps its own text).
     */
    private var sharedDraft: Pair<String, String>? = null

    fun offerSharedDraft(draft: Pair<String, String>) {
        sharedDraft = draft
    }

    fun takeSharedDraft(): Pair<String, String>? = sharedDraft.also { sharedDraft = null }

    fun loadKnown() = loadKnown(keepError = false)

    private fun loadKnown(keepError: Boolean) {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(loadingKnown = true)
            try {
                val scope = syncedSpaces(client, started) ?: return@launch
                val spaces = scope.ids
                val beliefs = if (spaces.isEmpty()) null else client.beliefs(spaces)
                if (started != pairing) return@launch
                if (!current(started, scope)) {
                    _state.value = _state.value.copy(loadingKnown = false)
                    return@launch
                }
                _state.value = _state.value.copy(
                    // Newest first: what someone just accepted is what they are most likely
                    // to want to look at, or take back.
                    known = beliefs?.items?.sortedByDescending { it.acceptedAt.orEmpty() }
                        ?: emptyList(),
                    knownTruncated = beliefs?.truncated ?: false,
                    knownMissesRecent = beliefs?.missesOnlyOlder == false,
                    loadingKnown = false,
                    error = if (keepError) _state.value.error else null,
                )
            } catch (error: Exception) {
                if (started != pairing) return@launch
                _state.value = _state.value.copy(
                    loadingKnown = false,
                    error = error.message ?: "Could not reach the Brain Server.",
                )
            }
        }
    }

    /**
     * Load the belief graph and lay it out away from the main thread: the layout is quadratic in
     * points, and at a few hundred of them that is a visible stall on a phone.
     */
    fun loadGraph() {
        val started = pairing
        val client = app.client() ?: return
        val request = ++graphRequest
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(loadingGraph = true)
            try {
                val scope = syncedSpaces(client, started) ?: return@launch
                val book = app.accounts.book.value
                val chosen = graphChoice(book.spaces, book.data.graphSpace)
                // Asked for one organization, the server's limit is all that organization's.
                val spaces = scope.ids.filter { chosen == null || it == chosen }
                val graph = if (spaces.isEmpty()) BeliefGraph() else client.beliefGraph(spaces)
                val layout = withContext(Dispatchers.Default) {
                    // Shaped like the screen it is seen on (less the bars), so a phone held upright
                    // is filled top to bottom instead of showing a square in the middle.
                    val metrics = app.resources.displayMetrics
                    val aspect = (metrics.heightPixels * 0.78f) / metrics.widthPixels.coerceAtLeast(1)
                    layoutBySpace(graph.nodes, graph.edges, book.spaces.inDisplayOrder().map { it.id }, aspect = aspect)
                }
                // Another space was picked meanwhile: that request's answer is the one to show.
                if (started != pairing || request != graphRequest) return@launch
                if (!current(started, scope)) {
                    _state.value = _state.value.copy(loadingGraph = false)
                    return@launch
                }
                _state.value = _state.value.copy(
                    graph = graph,
                    graphLayout = layout,
                    loadingGraph = false,
                    error = null,
                )
            } catch (error: Exception) {
                if (started != pairing || request != graphRequest) return@launch
                _state.value = _state.value.copy(
                    loadingGraph = false,
                    error = error.message ?: "Could not reach the Brain Server.",
                )
            }
        }
    }

    /**
     * Take back something the brain believes (§19.5, ADR 0012).
     *
     * The claim is kept and marked withdrawn, with the person's reason, and what rested on it is
     * flagged for re-reading. Queued like every other decision, so it survives a tunnel.
     */
    fun withdrawBelief(belief: Belief, reason: String) {
        decide(
            claimRetractCommand(belief.spaceId, belief.id, reason),
            sent = "Withdrawn. Anything that rested on it is marked for re-reading.",
            reload = { keepError -> loadKnown(keepError) },
        )
    }

    /** Queue, send if there is signal, and reload the list from the server's answer. */
    private fun decide(
        command: PendingCommand,
        sent: String?,
        reload: (keepError: Boolean) -> Unit = { keepError -> loadReview(keepError) },
    ) = sendQueued(command, sent, reload, alreadyQueued = false)

    private fun sendQueued(
        command: PendingCommand,
        sent: String?,
        reload: (keepError: Boolean) -> Unit,
        alreadyQueued: Boolean,
    ) {
        val started = pairing
        val owned = command.copy(accountId = command.accountId ?: app.accounts.current)
        viewModelScope.launch {
            if (!alreadyQueued) commands.insert(owned)
            val result = app.commands.drain()
            if (started != pairing) return@launch
            if (result.deferred > 0) UploadWorker.enqueue(app)
            val refusedReason = if (result.refused > 0) {
                commands.refusedReason(command.clientCommandId) ?: "The brain refused that."
            } else {
                null
            }
            if (started != pairing) return@launch
            _state.value = _state.value.copy(
                undo = if (refusedReason == null) _state.value.undo else null,
                message = when {
                    result.refused > 0 -> null
                    // A null [sent] speaks for itself, by offering Undo.
                    sent == null -> _state.value.message
                    result.sent > 0 -> sent
                    owned.spaceId.isEmpty() -> "Saved on this phone. Choose where to save it so it can be sent."
                    else -> "Saved on this phone. It will reach the brain when there is signal."
                },
                error = refusedReason,
            )
            if (result.sent > 0 || result.refused > 0) reload(true)
        }
    }

    // --- Missions (§9.5) ----------------------------------------------------------------------

    /** The server's refusal in words a person can act on. 403 is ADR 0023's "a person decides". */
    private fun missionProblem(error: Exception): String = when {
        error is BrainError && error.status == 403 ->
            "The brain did not accept this phone as a person for that. ${error.problem.detail.orEmpty()}".trim()
        error is BrainError && error.status == 409 ->
            "The mission changed somewhere else in the meantime. Showing the latest; try again."
        error is BrainError && error.status == 404 -> "That mission is gone, or in an organization this phone cannot see."
        else -> error.message ?: "Could not reach the Brain Server."
    }

    /** Every mission, closed ones too, for the missions screen. The home keeps the open ones. */
    fun loadMissions(keepError: Boolean = false) {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(loadingMissions = true)
            try {
                val scope = syncedSpaces(client, started) ?: return@launch
                val spaces = scope.ids
                val all = if (spaces.isEmpty()) emptyList() else client.allMissions(spaces).items
                val open = all.filter { !isTerminalMissionState(it.state) }
                app.cacheIfCurrent(started, scope.version) { app.cache.putMissions(open) }
                if (started != pairing) return@launch
                if (!current(started, scope)) {
                    _state.value = _state.value.copy(loadingMissions = false)
                    return@launch
                }
                _state.value = _state.value.copy(
                    allMissions = all,
                    missions = open,
                    loadingMissions = false,
                    error = if (keepError) _state.value.error else null,
                )
            } catch (error: Exception) {
                if (started != pairing) return@launch
                _state.value = _state.value.copy(loadingMissions = false, error = missionProblem(error))
            }
        }
    }

    /** One mission and its history. The history is best-effort: the snapshot is what matters. */
    fun openMission(missionId: String, keepError: Boolean = false) {
        val started = pairing
        val client = app.client() ?: return
        // Reloads overlap after a decision: only the last one asked for is shown.
        val request = ++missionRequest
        viewModelScope.launch {
            if (started != pairing) return@launch
            val same = _state.value.mission?.mission?.id == missionId
            _state.value = _state.value.copy(
                goneMission = null,
                loadingMission = true,
                mission = if (same) _state.value.mission else null,
                missionTimeline = if (same) _state.value.missionTimeline else emptyList(),
                error = if (keepError) _state.value.error else null,
            )
            try {
                val scope = syncedSpaces(client, started) ?: return@launch
                val spaces = scope.ids
                val snapshot = client.mission(missionId, spaces)
                val timeline = runCatching { client.missionTimeline(missionId, spaces).items }
                    .getOrDefault(emptyList())
                if (started != pairing || request != missionRequest) return@launch
                if (!current(started, scope)) {
                    _state.value = _state.value.copy(loadingMission = false)
                    return@launch
                }
                _state.value = _state.value.copy(
                    mission = snapshot,
                    missionTimeline = timeline,
                    loadingMission = false,
                )
            } catch (error: Exception) {
                if (started != pairing || request != missionRequest) return@launch
                if (error is BrainError && error.status == 404) {
                    val state = _state.value
                    _state.value = state.copy(
                        goneMission = missionId,
                        mission = null,
                        missionTimeline = emptyList(),
                        missions = state.missions.filterNot { it.id == missionId },
                        allMissions = state.allMissions?.filterNot { it.id == missionId },
                        entities = null,
                        undo = null,
                        loadingMission = false,
                        error = null,
                    )
                    app.cache.forgetMission(missionId)
                    return@launch
                }
                _state.value = _state.value.copy(loadingMission = false, error = missionProblem(error))
            }
        }
    }

    /**
     * Create a mission, and start it when [start] is set (a new one is a draft).
     *
     * Queued like every other decision (`mission.create` in the command batch), so it works with
     * no signal: the form closes at once, the mission shows in the list as waiting to send, and
     * it becomes a real one when the queue drains. "Start now" is written as a second command
     * as soon as the server has named the mission.
     */
    fun createMission(
        title: String,
        objective: String,
        definitionOfDone: String,
        start: Boolean,
        /** What the form shows. It is not the recording destination and does not change it. */
        organization: Space?,
        onQueued: () -> Unit,
    ) {
        val to = app.accounts.organizationTarget(organization?.id, app.credentials.load()?.deviceId)
        if (to == null) {
            _state.value = _state.value.copy(error = NOWHERE_TO_WRITE)
            return
        }
        val command = missionCreateCommand(to.spaceId, title, objective, definitionOfDone, start)
            .copy(accountId = to.accountId)
        _state.value = _state.value.copy(error = null)
        // The row is written before anything else happens, so the list can show it at once.
        viewModelScope.launch {
            commands.insert(command)
            onQueued()
            sendQueued(
                command,
                sent = organization?.let { "Mission created in ${it.label}." } ?: "Mission created.",
                reload = { keepError -> loadMissions(keepError) },
                alreadyQueued = true,
            )
        }
    }

    /**
     * Move a mission. Closing and reopening are a person's decision, which this phone makes.
     * Queued with the version the person saw; a conflict comes back per item and the mission
     * is read again.
     */
    fun moveMission(missionId: String, toState: String, reason: String?) {
        val snapshot = _state.value.mission?.takeIf { it.mission.id == missionId }
        // The mission's own space, never the capture destination.
        val spaceId = snapshot?.mission?.spaceId
            ?: _state.value.allMissions?.firstOrNull { it.id == missionId }?.spaceId
        if (spaceId == null) {
            _state.value = _state.value.copy(error = "Open the mission again, then move it.")
            return
        }
        decide(
            missionTransitionCommand(spaceId, missionId, toState, reason, snapshot?.version),
            sent = "Moved to ${missionStateName(toState).lowercase()}.",
            reload = { keepError ->
                openMission(missionId, keepError)
                loadMissions(keepError)
            },
        )
    }

    // --- Moving a mission to another organization -----------------------------------------------

    /** An older server has no such route, and then nothing is offered. */
    fun loadMovable(missionId: String) {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            val can = runCatching { client.missionMove(missionId).canMove }.getOrDefault(false)
            if (started == pairing) _state.value = _state.value.copy(movableMission = missionId.takeIf { can })
        }
    }

    fun askMoveMission(missionId: String, sourceId: String) {
        _state.value = _state.value.copy(moving = MissionMoving(missionId, sourceId))
    }

    fun cancelMoveMission() {
        if (_state.value.moving?.busy != true) _state.value = _state.value.copy(moving = null)
    }

    fun chooseMoveTarget(spaceId: String) {
        val asked = _state.value.moving ?: return
        val started = pairing
        val chosen = asked.copy(targetId = spaceId, preview = null, error = null)
        _state.value = _state.value.copy(moving = chosen)
        viewModelScope.launch {
            val answer = try {
                val client = app.client()
                if (client == null) {
                    chosen.copy(error = "Connect to move this mission.")
                } else {
                    chosen.copy(preview = client.missionMove(asked.missionId, spaceId))
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                chosen.copy(error = moveProblem(error))
            }
            // Only if that choice is still the one on screen.
            if (started == pairing && _state.value.moving == chosen) _state.value = _state.value.copy(moving = answer)
        }
    }

    fun confirmMoveMission() {
        val asked = _state.value.moving ?: return
        val target = _state.value.spaces.firstOrNull { it.id == asked.targetId } ?: return
        if (asked.busy || asked.preview?.canMove != true) return
        val started = pairing
        _state.value = _state.value.copy(moving = asked.copy(busy = true, error = null))
        fun failed(words: String) {
            if (started == pairing) _state.value = _state.value.copy(moving = asked.copy(error = words))
        }
        val snapshot = _state.value.mission?.takeIf { it.mission.id == asked.missionId }
        val loops = snapshot?.openLoops.orEmpty().map { it.id }.toSet() +
            _state.value.openQuestions.orEmpty().filter { it.missionId == asked.missionId }.map { it.loop.id }
        viewModelScope.launch {
            try {
                val recording = app.capture.state.value
                if (recording.phase != CapturePhase.IDLE && recording.missionId == asked.missionId) {
                    return@launch failed("Stop the recording for this mission first.")
                }
                suspend fun held() = heldForMission(
                    asked.missionId, loops, commands.all(), dao.all(), app.accounts.current,
                )
                // What waits goes first, to the organization it was meant for.
                if (held() > 0) {
                    app.commands.drain()
                    app.uploader.drain()
                    held().takeIf { it > 0 }?.let { return@launch failed(heldWords(it)) }
                }
                val client = app.client() ?: return@launch failed("Connect to move this mission.")
                val moved = client.moveMission(asked.missionId, target.id, snapshot?.version)
                if (started != pairing) return@launch
                movedMission(asked.missionId, moved, target)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                failed(moveProblem(error))
                // What is shown may be what made it fail.
                openMission(asked.missionId, keepError = true)
            }
        }
    }

    /** Show the truth at once, then read it again: what stayed behind has left the mission. */
    private suspend fun movedMission(missionId: String, moved: MissionMoved, target: Space) {
        val state = _state.value
        fun MissionListItem.there() = if (id == missionId) movedTo(moved.spaceId) else this
        _state.value = state.copy(
            moving = null,
            message = "Moved to ${target.label}.",
            missions = state.missions.map { it.there() },
            allMissions = state.allMissions?.map { it.there() },
            mission = state.mission?.let { if (it.mission.id == missionId) it.after(moved) else it },
            openQuestions = state.openQuestions?.map {
                if (it.missionId == missionId) it.copy(spaceId = moved.spaceId) else it
            },
            suggestions = null,
            entities = null,
            graph = null,
            graphLayout = emptyMap(),
            notifications = emptyList(),
            unreadCount = 0,
            undo = null,
        )
        // Any of them may quote what did not travel.
        app.cache.forgetNotifications()
        app.notifier.cancelAll()
        openMission(missionId)
        loadMissions()
        loadInbox()
        loadSuggestions()
        loadOpenQuestions()
        loadReview(keepError = true)
        loadKnown()
        if (state.graph != null) loadGraph()
        refresh()
        if (_state.value.allNotes.opened) reloadNotes()
    }

    // --- Notes in missions (ADR 0027) -------------------------------------------------------

    /** Suggestions across the spaces this person may decide in. Quiet: a failure keeps the last. */
    fun loadSuggestions() {
        val started = pairing
        val client = app.client() ?: return
        val version = app.accounts.version
        val spaces = app.accounts.book.value.spaces.writable().map { it.id }
        val request = suggestionRequests.begin(spaces)
        viewModelScope.launch {
            val waiting = runCatching { client.waitingNotes(spaces) }
            val now = app.accounts.book.value.spaces.writable().map { it.id }
            if (app.holds(started, version) && suggestionRequests.isCurrent(request, now) && waiting.isSuccess) {
                _state.value = _state.value.copy(suggestions = waiting.getOrNull())
            }
        }
    }

    private fun closeNoteMissions() {
        _state.value = _state.value.copy(noteMissions = null, undo = null)
    }

    fun loadNoteMissions(evidenceId: String) {
        val started = pairing
        val version = app.accounts.version
        val same = _state.value.noteMissions?.takeIf { it.evidenceId == evidenceId }
        _state.value = _state.value.copy(noteMissions = same ?: NoteMissionsView(evidenceId))
        val client = app.client() ?: return
        val request = ++noteMissionsRequest
        viewModelScope.launch {
            val view = runCatching { client.noteMissions(evidenceId) }.fold(
                { NoteMissionsView(evidenceId, it) },
                {
                    if (it is BrainError && it.status == 404) {
                        NoteMissionsView(evidenceId, unsupported = true)
                    } else {
                        NoteMissionsView(evidenceId, same?.answer, failed = true)
                    }
                },
            )
            if (request == noteMissionsRequest && app.holds(started, version) &&
                _state.value.noteMissions?.evidenceId == evidenceId
            ) {
                _state.value = _state.value.copy(noteMissions = view)
            }
        }
    }

    /** Link, unlink or dismiss. Queued like every decision; [spaceId] is the mission's. */
    fun decideNote(
        decision: NoteDecision,
        spaceId: String,
        missionId: String,
        evidenceId: String,
        /** The `decision_version` of what was tapped, when the server gave one. */
        seen: Int?,
    ) {
        val link = NoteLink(missionId, evidenceId)
        val undo = when (decision) {
            NoteDecision.LINK_NOTE ->
                Undo(++undoId, "Added to the mission.", NoteDecision.UNLINK_NOTE, spaceId, link)
            NoteDecision.UNLINK_NOTE ->
                Undo(++undoId, "Removed from the mission.", NoteDecision.LINK_NOTE, spaceId, link)
            // The server has no way back to "undecided".
            NoteDecision.DISMISS_NOTE -> null
        }
        _state.value = _state.value.copy(undo = undo, error = null)
        sendNoteDecision(
            decision, spaceId, link, seen,
            sent = if (undo == null) "Not suggested again. You can still add it by hand." else null,
        )
    }

    fun undoNoteDecision(undo: Undo) {
        _state.value = _state.value.copy(undo = null)
        // The queue knows which version the decision being undone leaves behind.
        sendNoteDecision(undo.decision, undo.spaceId, undo.link, seen = null, sent = "Undone.")
    }

    fun undoShown(undo: Undo) {
        if (_state.value.undo?.id == undo.id) _state.value = _state.value.copy(undo = null)
    }

    private fun sendNoteDecision(
        decision: NoteDecision,
        spaceId: String,
        link: NoteLink,
        seen: Int?,
        sent: String?,
    ) {
        val account = app.accounts.current
        viewModelScope.launch {
            // One at a time: each is numbered after the one before it.
            val command = decisionOrder.withLock {
                queueNoteDecision(commands, decision, spaceId, link, seen, account)
            }
            sendQueued(
                command,
                sent = sent,
                reload = { keepError ->
                    reloadMissionViews(keepError)
                    loadSuggestions()
                },
                alreadyQueued = true,
            )
        }
    }

    fun loadEntities(spaceId: String) {
        val started = pairing
        val client = app.client() ?: return
        val version = app.accounts.version
        _state.value = _state.value.copy(entities = null)
        val request = entityRequests.begin(spaceId)
        viewModelScope.launch {
            val found = runCatching { client.entities(listOf(spaceId)).items }
            if (app.holds(started, version) && entityRequests.isCurrent(request, spaceId)) {
                found.onSuccess { _state.value = _state.value.copy(entities = EntityChoices(spaceId, it)) }
                    .onFailure { _state.value = _state.value.copy(error = "The list of names could not be read.") }
            }
        }
    }

    fun setMissionEntities(spaceId: String, missionId: String, entityIds: List<String>) {
        decide(
            missionEntitiesCommand(spaceId, missionId, entityIds),
            sent = "Saved what the mission is about.",
            reload = { keepError ->
                openMission(missionId, keepError)
                loadSuggestions()
            },
        )
    }

    /** The mission's own space, never the capture destination. Null when it may not be written. */
    fun missionCaptureTarget(missionId: String, spaceId: String): CaptureTarget? =
        app.accounts.missionTarget(missionId, spaceId)

    /** Says why on screen when a recording for a mission cannot start. */
    fun missionRecordingTarget(missionId: String, spaceId: String): CaptureTarget? =
        missionCaptureTarget(missionId, spaceId).also {
            if (it == null) _state.value = _state.value.copy(error = CANNOT_WRITE_MISSION)
        }

    /**
     * Every open question, with or without a mission, all pages read (`GET /v1/open-loops`).
     */
    fun loadOpenQuestions(keepError: Boolean = false) {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(loadingQuestions = true)
            try {
                val scope = syncedSpaces(client, started) ?: return@launch
                val spaces = scope.ids
                val loops = if (spaces.isEmpty()) emptyList() else client.allOpenLoops(spaces)
                if (started != pairing) return@launch
                if (!current(started, scope)) {
                    _state.value = _state.value.copy(loadingQuestions = false)
                    return@launch
                }
                _state.value = _state.value.copy(
                    openQuestions = orderOpenQuestions(loops.map { it.toOpenQuestion() }),
                    openQuestionCount = loops.size,
                    loadingQuestions = false,
                    error = if (keepError) _state.value.error else null,
                )
            } catch (error: Exception) {
                if (started != pairing) return@launch
                _state.value = _state.value.copy(loadingQuestions = false, error = missionProblem(error))
            }
        }
    }

    private fun reloadAfterAnswer(missionId: String?): (Boolean) -> Unit = { keepError ->
        loadOpenQuestions(keepError)
        if (missionId != null && _state.value.mission?.mission?.id == missionId) openMission(missionId, keepError)
    }

    /** Answer an open question. A person's answer closes it. Queued, so it survives a tunnel. */
    fun answerQuestion(question: OpenQuestion, answer: String) {
        decide(
            openLoopAnswerCommand(question.spaceId, question.loop.id, answer),
            sent = "Answered.",
            reload = reloadAfterAnswer(question.missionId),
        )
    }

    /** Discard an agent's proposed answer. The question stays open for a person to answer. */
    fun dismissProposedAnswer(question: OpenQuestion) {
        decide(
            openLoopDismissCommand(question.spaceId, question.loop.id),
            sent = "Proposal dismissed. The question is still open.",
            reload = reloadAfterAnswer(question.missionId),
        )
    }

    /** Forget a refused decision once the person has read why. Pending ones are not offered. */
    fun dismissCommand(command: PendingCommand) {
        if (command.state != PendingCommand.STATE_REFUSED) return
        viewModelScope.launch { commands.delete(command.clientCommandId) }
    }

    fun dismissMessage() {
        _state.value = _state.value.copy(message = null)
    }

    fun dismissError() {
        _state.value = _state.value.copy(error = null)
    }

    /** Where recordings live until they are sent. Private to the app, cleared on uninstall. */
    fun newRecordingFile(): File =
        File(app.filesDir, "recordings").apply { mkdirs() }
            .resolve("${UUID.randomUUID()}.ogg")

    fun discard(note: OutboxNote) {
        viewModelScope.launch { app.uploader.delete(note.id) }
    }

    fun sendAgain(id: String) {
        val started = pairing
        viewModelScope.launch {
            dao.retry(id)
            UploadWorker.enqueue(app)
            sendWhatIsWaiting(started)
        }
    }

    // --- Naming a note -------------------------------------------------------------------------

    fun savedRecordingShown() {
        app.savedRecording.value = null
    }

    fun checkRename() {
        if (_state.value.canRename != null) return
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            val can = runCatching { client.canRenameNotes() }.getOrNull()
            if (started == pairing && can != null) _state.value = _state.value.copy(canRename = can)
        }
    }

    fun askRename(asked: Renaming) {
        _state.value = _state.value.copy(renaming = asked)
    }

    fun askRenameUnsent(rowId: String, kind: String) {
        viewModelScope.launch {
            val asked = if (kind == NOTE_KIND_TEXT) {
                val title = _state.value.local.firstOrNull { it.rowId == rowId }?.item?.title
                Renaming(rowId, RenameTarget.WRITTEN, title.orEmpty())
            } else {
                val note = dao.all().firstOrNull { it.id == rowId } ?: return@launch
                Renaming(rowId, RenameTarget.RECORDING, note.title.orEmpty(), voices = note.diarize)
            }
            askRename(asked)
        }
    }

    fun cancelRename() {
        if (_state.value.renaming?.busy != true) _state.value = _state.value.copy(renaming = null)
    }

    fun rename(typed: String, voices: Boolean?) {
        val asked = _state.value.renaming ?: return
        if (asked.busy) return
        val started = pairing
        val title = noteName(typed)
        _state.value = _state.value.copy(renaming = asked.copy(busy = true, error = null))
        fun show(dialog: Renaming?) {
            if (started == pairing) _state.value = _state.value.copy(renaming = dialog)
        }
        fun failed(words: String, dialog: Renaming = asked) = show(dialog.copy(busy = false, error = words))
        viewModelScope.launch {
            try {
                val here = when (asked.target) {
                    RenameTarget.RECORDING -> app.uploader.describe(asked.id, title, voices == true)
                    RenameTarget.WRITTEN -> app.commands.rename(asked.id, title)
                    RenameTarget.SERVER -> Naming.Sent(asked.id)
                }
                when (here) {
                    Naming.Done -> {
                        _state.value.written?.takeIf { asked.target == RenameTarget.WRITTEN }?.let {
                            _state.value = _state.value.copy(written = it.copy(title = title))
                        }
                        show(null)
                    }
                    Naming.Gone -> show(null)
                    Naming.Sending -> failed("It is being sent. Rename it once it has arrived.")
                    is Naming.Sent -> {
                        val client = app.client() ?: return@launch failed("Connect to rename this note.")
                        val there = asked.copy(id = here.evidenceId, target = RenameTarget.SERVER, voices = null)
                        if (voices != asked.voices) {
                            return@launch failed("It had already been sent, so the voices cannot change.", there)
                        }
                        if (client.canRenameNotes() == false) {
                            return@launch failed("This server cannot rename a note once it is sent.", there)
                        }
                        val result = client.renameNote(here.evidenceId, title)
                        if (started != pairing) return@launch
                        renamed(here.evidenceId, result)
                        show(null)
                    }
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                failed(renameProblem(error))
            }
        }
    }

    /** The server has the new name: show it without waiting for the lists to be read again. */
    private suspend fun renamed(id: String, result: RenameResult) {
        fun NoteListItem.named() =
            if (this.id == id) copy(title = result.title, titleIsAuto = result.titleIsAuto) else this
        val state = _state.value
        _state.value = state.copy(
            notes = state.notes.map { it.named() },
            allNotes = state.allNotes.copy(page = state.allNotes.page.copy(items = state.allNotes.page.items.map { it.named() })),
            open = state.open?.let {
                if (it.id == id) it.copy(title = result.title, titleIsAuto = result.titleIsAuto) else it
            },
            written = state.written?.let {
                if (it.id == id) it.copy(title = result.title, titleIsAuto = result.titleIsAuto) else it
            },
        )
        // A row that still stands in for the note in the lists.
        dao.all().filter { it.evidenceId == id }.forEach { dao.describe(it.id, result.title, it.diarize) }
        refresh()
        if (_state.value.allNotes.opened) reloadNotes()
    }

    // --- Deleting a note -----------------------------------------------------------------------

    /** Whether the open note may be deleted. Not knowing, or an older server, offers nothing. */
    fun loadDeletion(evidenceId: String) {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            val preview = runCatching { client.deletionPreview(evidenceId) }.getOrNull()
            if (started == pairing && preview != null) {
                _state.value = _state.value.copy(deletable = evidenceId to preview)
            }
        }
    }

    fun askDelete(evidenceId: String, kind: String, spaceId: String, routeId: String) {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            // Asked again, so the dialog counts what is true now.
            val preview = runCatching { client.deletionPreview(evidenceId) }
                .getOrElse { _state.value.deletable?.takeIf { it.first == evidenceId }?.second }
            if (started != pairing || preview == null) return@launch
            _state.value = _state.value.copy(
                deletable = evidenceId to preview,
                deletion = preview.takeIf { it.canDelete }?.let {
                    PendingDeletion(evidenceId, kind, spaceId, it, setOf(evidenceId, routeId))
                },
            )
        }
    }

    fun askDeleteUnsent(rowId: String, kind: String, spaceId: String) {
        _state.value = _state.value.copy(deletion = PendingDeletion(rowId, kind, spaceId, preview = null))
    }

    fun cancelDeletion() {
        if (_state.value.deletion?.busy != true) _state.value = _state.value.copy(deletion = null)
    }

    fun confirmDeletion() {
        val asked = _state.value.deletion ?: return
        if (asked.busy) return
        val started = pairing
        _state.value = _state.value.copy(deletion = asked.copy(busy = true, error = null))
        fun failed(words: String, dialog: PendingDeletion = asked) {
            if (started == pairing) {
                _state.value = _state.value.copy(deletion = dialog.copy(busy = false, error = words))
            }
        }
        viewModelScope.launch {
            try {
                if (asked.preview == null) {
                    val removal = if (asked.kind == NOTE_KIND_TEXT) {
                        app.commands.delete(asked.id)
                    } else {
                        app.uploader.delete(asked.id)
                    }
                    when (removal) {
                        Removal.Erased -> finishDeletion(asked)
                        Removal.Unsure -> failed("It may already have reached the server. Connect to delete it.")
                        // It did arrive: the server's deletion, and its own words, apply.
                        is Removal.Sent -> {
                            val client = app.client() ?: return@launch failed("Connect to delete it.")
                            val preview = client.deletionPreview(removal.evidenceId)
                            val dialog = asked.copy(
                                id = removal.evidenceId,
                                preview = preview,
                                shownAs = asked.shownAs + removal.evidenceId,
                            )
                            if (preview.canDelete) {
                                failed("It had already been sent. Deleting it now erases it on the server.", dialog)
                            } else {
                                failed("It had already been sent, and you may not delete it there.", dialog)
                            }
                        }
                    }
                } else {
                    val client = app.client() ?: return@launch failed("Connect to delete this note.")
                    client.deleteNote(asked.id)
                    if (started != pairing) return@launch
                    leftThePhone(asked.id, app.accounts.current)
                    finishDeletion(asked)
                    refresh()
                    if (_state.value.allNotes.opened) reloadNotes()
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                failed(deletionProblem(error))
            }
        }
    }

    private fun finishDeletion(done: PendingDeletion) {
        closeDetail()
        _state.value = _state.value.copy(deletion = null, deleted = done.shownAs)
    }

    fun deletionShown() {
        _state.value = _state.value.copy(deleted = emptySet())
    }
}
