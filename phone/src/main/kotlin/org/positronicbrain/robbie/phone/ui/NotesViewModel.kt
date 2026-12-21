package org.positronicbrain.robbie.phone.ui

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
import org.positronicbrain.robbie.core.AttentionPreferences
import org.positronicbrain.robbie.core.AudioEvidence
import org.positronicbrain.robbie.core.AudioEvidenceDetail
import org.positronicbrain.robbie.core.Belief
import org.positronicbrain.robbie.core.BeliefGraph
import org.positronicbrain.robbie.core.GraphPoint
import org.positronicbrain.robbie.core.layoutGraph
import org.positronicbrain.robbie.core.SearchHit
import org.positronicbrain.robbie.core.CommandDao
import org.positronicbrain.robbie.core.DeviceSummary
import org.positronicbrain.robbie.core.BrainError
import org.positronicbrain.robbie.core.CreateMissionBody
import org.positronicbrain.robbie.core.MissionListItem
import org.positronicbrain.robbie.core.MissionSnapshot
import org.positronicbrain.robbie.core.MissionStates
import org.positronicbrain.robbie.core.OpenQuestion
import org.positronicbrain.robbie.core.TimelineEntry
import org.positronicbrain.robbie.core.TransitionMissionBody
import org.positronicbrain.robbie.core.isTerminalMissionState
import org.positronicbrain.robbie.core.missionStateName
import org.positronicbrain.robbie.core.openLoopAnswerCommand
import org.positronicbrain.robbie.core.openLoopDismissCommand
import org.positronicbrain.robbie.core.orderOpenQuestions
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import org.positronicbrain.robbie.core.Notification
import org.positronicbrain.robbie.core.OutboxDao
import org.positronicbrain.robbie.core.OutboxNote
import org.positronicbrain.robbie.core.PendingCommand
import org.positronicbrain.robbie.core.ReviewClaim
import org.positronicbrain.robbie.core.TranscriptEdit
import org.positronicbrain.robbie.core.TranscriptSegment
import org.positronicbrain.robbie.core.claimAcceptCommand
import org.positronicbrain.robbie.core.claimProposalCommand
import org.positronicbrain.robbie.core.claimRetractCommand
import org.positronicbrain.robbie.core.sha256Of
import org.positronicbrain.robbie.core.textCaptureCommand
import org.positronicbrain.robbie.core.transcriptCorrectionCommand
import org.positronicbrain.robbie.core.transcriptPatches
import org.positronicbrain.robbie.phone.RobbieApp
import org.positronicbrain.robbie.phone.audio.RecordingService
import org.positronicbrain.robbie.phone.sync.InboxWorker
import org.positronicbrain.robbie.phone.sync.UploadWorker

data class NotesState(
    /** True once this phone holds a device credential (spec §7.5). */
    val paired: Boolean = false,
    val spaceId: String? = null,
    val queued: List<OutboxNote> = emptyList(),
    /** Decisions waiting for a network: corrections and citations (§17.3). */
    val queuedCommands: List<PendingCommand> = emptyList(),
    val notes: List<AudioEvidence> = emptyList(),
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
    /** A mission write in flight (create or move), so its button cannot be pressed twice. */
    val savingMission: Boolean = false,
    /** Open questions across open missions, ordered for answering. Null until first read. */
    val openQuestions: List<OpenQuestion>? = null,
    val loadingQuestions: Boolean = false,
    /** A short confirmation to show once, then dismiss. */
    val message: String? = null,
    val savingTranscript: Boolean = false,
    /**
     * The screen is showing what the phone remembered, not what the server currently holds.
     *
     * §17.3 — "mostrar claramente que el contexto puede estar obsoleto". A stale list that does
     * not say it is stale is worse than an empty one.
     */
    val fromCache: Boolean = false,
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

    init {
        _state.value = _state.value.copy(paired = app.credentials.load() != null)
        viewModelScope.launch {
            dao.watchAll().collect { queued -> _state.value = _state.value.copy(queued = queued) }
        }
        viewModelScope.launch {
            commands.watchAll().collect { pending ->
                _state.value = _state.value.copy(queuedCommands = pending)
            }
        }
        // What this phone already knows, before any network call — §17.1. A cold start with no
        // signal used to show an empty list, which is indistinguishable from having no notes.
        val started = pairing
        viewModelScope.launch { showCached(started) }
        refresh()
    }

    /** Fill the screen from the local cache. Returns false when there is nothing remembered. */
    private suspend fun showCached(started: Long): Boolean {
        val notes = app.cache.notes()
        val missions = app.cache.missions()
        val notifications = app.cache.notifications()
        val unreadCount = app.cache.unreadCount()
        if (started != pairing ||
            (notes.isEmpty() && missions.isEmpty() && notifications.isEmpty())) return false
        _state.value = _state.value.copy(
            notes = if (notes.isEmpty()) _state.value.notes else notes,
            missions = if (missions.isEmpty()) _state.value.missions else missions,
            notifications = if (notifications.isEmpty()) {
                _state.value.notifications
            } else {
                notifications
            },
            unreadCount = unreadCount,
            // Where a new recording goes when `/v1/me` cannot be reached. Taken from the last
            // note this phone saw, so recording works on a cold start with no signal — which is
            // the situation the whole outbox exists for.
            spaceId = _state.value.spaceId ?: notes.firstOrNull()?.spaceId,
            fromCache = true,
        )
        return true
    }

    private suspend fun cacheIfCurrent(started: Long, write: suspend () -> Unit) =
        app.cacheIfCurrent(started, write)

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
                app.deviceAuth.pair(baseUrl, code, deviceName.ifBlank { "Phone" })
                // Proves the whole exchange rather than just the enrollment: this is the first
                // request that uses a device token, and if it fails the pairing is worthless.
                val me = app.client()!!.me()
                if (started != pairing) return@launch
                _state.value = _state.value.copy(
                    paired = true,
                    spaceId = me.spaces.firstOrNull()?.id,
                    loading = false,
                )
                refresh()
                InboxWorker.schedule(app)
                UploadWorker.enqueue(app)
            } catch (error: Exception) {
                if (started != pairing) return@launch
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
     * The device row on the server is deliberately left alone — see `DeviceAuth.unpair`. Queued
     * work is kept: it belongs to whoever pairs this phone to the same server next, and
     * discarding it here would delete something a person did.
     */
    fun unpair() {
        app.invalidatePairing()
        app.deviceAuth.unpair()
        InboxWorker.cancel(app)
        // Nothing of the previous person is left readable on this device (§19.5).
        viewModelScope.launch { app.clearPairingCache() }
        _state.value = NotesState(paired = false, queued = _state.value.queued)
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
            try {
                val me = client.me()
                val spaces = me.spaces.map { it.id }
                if (spaces.isEmpty()) return@launch
                val listed = client.listVoiceNotes(spaces)
                // Best-effort. Without missions a line still cannot be cited anywhere, but the
                // notes themselves are the reason this screen exists.
                val missions = runCatching { client.listMissions(spaces).items }.getOrDefault(
                    _state.value.missions,
                )
                if (started != pairing) return@launch
                // §17.1 — remembered so the next launch, or the next tunnel, has something to
                // show and something to correct.
                cacheIfCurrent(started) { app.cache.putNotes(spaces, listed.items) }
                cacheIfCurrent(started) { app.cache.putMissions(missions) }
                if (started != pairing) return@launch

                _state.value = _state.value.copy(
                    paired = true,
                    spaceId = _state.value.spaceId ?: spaces.first(),
                    notes = listed.items,
                    missions = missions,
                    fromCache = false,
                    error = null,
                )

                loadInbox()
                // The home screen counts what needs the person, so the review queue is read with
                // every refresh. Quietly: a failure here is not worth a message over the notes,
                // and a count that stays unknown is shown as unknown rather than as zero.
                runCatching { client.reviewQueue(spaces).items }.onSuccess { queue ->
                    if (started == pairing) _state.value = _state.value.copy(review = queue)
                }
                if (userInitiated) sendWhatIsWaiting(started)
            } catch (error: Exception) {
                if (started != pairing) return@launch
                showCached(started)
                if (started != pairing) return@launch
                // Offline is the normal case, not an error worth shouting about: the queue is
                // still visible and still growing.
                _state.value = _state.value.copy(
                    error = if (userInitiated) {
                        error.message ?: "Could not reach the Brain Server."
                    } else {
                        null
                    },
                )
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
                val spaces = client.me().spaces.map { it.id }
                val listed = client.listVoiceNotes(spaces)
                if (started != pairing) return@runCatching
                cacheIfCurrent(started) { app.cache.putNotes(spaces, listed.items) }
                if (started != pairing) return@runCatching
                _state.value = _state.value.copy(notes = listed.items, fromCache = false)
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
        viewModelScope.launch {
            runCatching { client.notifications(all = true) }
                .onSuccess { listed ->
                    if (started != pairing) return@onSuccess
                    cacheIfCurrent(started) { app.cache.putNotifications(listed.items) }
                    if (started != pairing) return@onSuccess
                    _state.value = _state.value.copy(
                        notifications = listed.items,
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
        val started = pairing
        viewModelScope.launch {
            val note = _state.value.notes.firstOrNull { it.id == evidenceId }
            val cached = app.cache.transcript(evidenceId)
            if (started != pairing) return@launch
            if (cached != null && note != null) {
                _state.value = _state.value.copy(
                    open = detailOf(note, cached),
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
                .onSuccess {
                    if (started != pairing) return@onSuccess
                    cacheIfCurrent(started) { app.cache.putTranscript(it) }
                    if (started != pairing) return@onSuccess
                    _state.value = _state.value.copy(open = it, openingNote = false, error = null)
                }
                .onFailure {
                    if (started != pairing) return@onFailure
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
        _state.value = _state.value.copy(open = null, openingNote = false)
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
        val started = pairing
        val patches = transcriptPatches(detail.transcript, edits)
        if (patches.isEmpty()) return

        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(savingTranscript = true, error = null)

            commands.insert(
                transcriptCorrectionCommand(detail.spaceId, evidenceId, patches),
            )
            // Show the person their own edit immediately. Without this a line they just fixed
            // still reads the way the machine heard it until the phone finds signal, which is
            // indistinguishable from the edit having been thrown away.
            cacheIfCurrent(started) { app.cache.applyCorrectionLocally(evidenceId, patches) }
            if (started != pairing) return@launch

            val result = app.commands.drain()
            if (started != pairing) return@launch
            // A correction made with no signal used to have nothing scheduled to send it: only
            // recording enqueued a worker, so a person who corrected a transcript and did not
            // then record anything waited until the next cold start.
            if (result.deferred > 0) UploadWorker.enqueue(app)

            // The server decides which lines count as corrected and which went back to the
            // model's own words, so its answer replaces the local one as soon as there is one.
            val fresh = runCatching { app.client()?.voiceNote(evidenceId) }.getOrNull()
            if (started != pairing) return@launch
            fresh?.let { cacheIfCurrent(started) { app.cache.putTranscript(it) } }
            if (started != pairing) return@launch
            val shown = fresh
                ?: app.cache.transcript(evidenceId)?.let { detail.copy(transcript = it) }
            if (started != pairing) return@launch

            _state.value = _state.value.copy(
                open = shown ?: _state.value.open,
                savingTranscript = false,
                message = if (result.deferred > 0) {
                    "Saved on this phone. It will reach the brain when there is signal."
                } else {
                    "Corrected."
                },
            )
            if (result.sent > 0) refresh()
        }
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
                ),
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
    fun writeNote(title: String, text: String, onResult: (error: String?) -> Unit) {
        val spaceId = _state.value.spaceId
        val started = pairing
        when {
            spaceId == null -> {
                onResult("No space to write into. Pair this phone with your Brain Server first.")
                return
            }
            text.isBlank() -> {
                onResult("There is nothing to save.")
                return
            }
        }
        viewModelScope.launch {
            val stored = runCatching { commands.insert(textCaptureCommand(spaceId!!, text, title)) }
            stored.exceptionOrNull()?.let {
                onResult("Could not save the note on this phone: ${it.message ?: "storage error"}")
                return@launch
            }
            onResult(null)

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
                val spaces = client.me().spaces.map { it.id }
                val queue = if (spaces.isEmpty()) emptyList() else client.reviewQueue(spaces).items
                if (started != pairing) return@launch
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
     * attached it goes as the person's own assertion, and the screen has already said so.
     */
    fun acceptClaim(claim: ReviewClaim) {
        decide(
            claimAcceptCommand(
                spaceId = claim.spaceId,
                claimId = claim.id,
                onMyWord = claim.inDoubt || claim.supportCount == 0,
            ),
            sent = if (claim.inDoubt) "Marked as still holding." else "Accepted.",
        )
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
                val spaces = client.me().spaces.map { it.id }
                val response = if (spaces.isEmpty()) null else client.search(trimmed, spaces)
                // A slow answer to an older query must not replace the newer one's.
                if (started != pairing || _state.value.searchQuery != trimmed) return@launch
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
                val spaces = client.me().spaces.map { it.id }
                val beliefs = if (spaces.isEmpty()) null else client.beliefs(spaces)
                if (started != pairing) return@launch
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
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(loadingGraph = true)
            try {
                val spaces = client.me().spaces.map { it.id }
                val graph = if (spaces.isEmpty()) BeliefGraph() else client.beliefGraph(spaces)
                val layout = withContext(Dispatchers.Default) {
                    // Shaped like the screen it is seen on (less the bars), so a phone held upright
                    // is filled top to bottom instead of showing a square in the middle.
                    val metrics = app.resources.displayMetrics
                    val aspect = (metrics.heightPixels * 0.78f) / metrics.widthPixels.coerceAtLeast(1)
                    layoutGraph(graph.nodes, graph.edges, aspect = aspect)
                }
                if (started != pairing) return@launch
                _state.value = _state.value.copy(
                    graph = graph,
                    graphLayout = layout,
                    loadingGraph = false,
                    error = null,
                )
            } catch (error: Exception) {
                if (started != pairing) return@launch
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
        sent: String,
        reload: (keepError: Boolean) -> Unit = { keepError -> loadReview(keepError) },
    ) {
        val started = pairing
        viewModelScope.launch {
            commands.insert(command)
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
                message = when {
                    result.refused > 0 -> null
                    result.sent > 0 -> sent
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
        error is BrainError && error.status == 404 -> "That mission is gone, or not in a space this phone can see."
        else -> error.message ?: "Could not reach the Brain Server."
    }

    /** Every mission, closed ones too, for the missions screen. The home keeps the open ones. */
    fun loadMissions() {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(loadingMissions = true)
            try {
                val spaces = client.me().spaces.map { it.id }
                val all = if (spaces.isEmpty()) emptyList() else client.allMissions(spaces).items
                if (started != pairing) return@launch
                val open = all.filter { !isTerminalMissionState(it.state) }
                cacheIfCurrent(started) { app.cache.putMissions(open) }
                if (started != pairing) return@launch
                _state.value = _state.value.copy(
                    allMissions = all,
                    missions = open,
                    loadingMissions = false,
                    error = null,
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
        viewModelScope.launch {
            if (started != pairing) return@launch
            val same = _state.value.mission?.mission?.id == missionId
            _state.value = _state.value.copy(
                loadingMission = true,
                mission = if (same) _state.value.mission else null,
                missionTimeline = if (same) _state.value.missionTimeline else emptyList(),
                error = if (keepError) _state.value.error else null,
            )
            try {
                val spaces = client.me().spaces.map { it.id }
                val snapshot = client.mission(missionId, spaces)
                val timeline = runCatching { client.missionTimeline(missionId, spaces).items }
                    .getOrDefault(emptyList())
                if (started != pairing) return@launch
                _state.value = _state.value.copy(
                    mission = snapshot,
                    missionTimeline = timeline,
                    loadingMission = false,
                )
            } catch (error: Exception) {
                if (started != pairing) return@launch
                _state.value = _state.value.copy(loadingMission = false, error = missionProblem(error))
            }
        }
    }

    /**
     * Create a mission, and start it when [start] is set (a new one is a draft). Online only:
     * the server's offline batch does not take mission commands. [onCreated] gets the new id.
     */
    fun createMission(
        title: String,
        objective: String,
        definitionOfDone: String,
        start: Boolean,
        onCreated: (String) -> Unit,
    ) {
        val started = pairing
        val client = app.client() ?: return
        val spaceId = _state.value.spaceId
        if (spaceId == null) {
            _state.value = _state.value.copy(error = "No space to put it in. Pair this phone first.")
            return
        }
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(savingMission = true, error = null)
            try {
                val created = client.createMission(
                    CreateMissionBody(
                        clientCommandId = UUID.randomUUID().toString(),
                        spaceId = spaceId,
                        title = title.trim(),
                        objective = objective.trim(),
                        definitionOfDone = definitionOfDone.trim().ifEmpty { null },
                    ),
                )
                // Starting is a second command: if it fails the mission still exists, as a draft.
                val startProblem = if (start && created.state == MissionStates.DRAFT) {
                    runCatching {
                        client.transitionMission(
                            created.missionId,
                            TransitionMissionBody(UUID.randomUUID().toString(), MissionStates.ACTIVE),
                        )
                    }.exceptionOrNull()
                } else {
                    null
                }
                if (started != pairing) return@launch
                _state.value = _state.value.copy(
                    savingMission = false,
                    message = if (startProblem == null) "Mission created." else null,
                    error = startProblem?.let { "Created as a draft. ${missionProblem(it as Exception)}" },
                )
                loadMissions()
                onCreated(created.missionId)
            } catch (error: Exception) {
                if (started != pairing) return@launch
                _state.value = _state.value.copy(savingMission = false, error = missionProblem(error))
            }
        }
    }

    /** Move a mission. Closing and reopening are a person's decision, which this phone makes. */
    fun moveMission(missionId: String, toState: String, reason: String?) {
        val started = pairing
        val client = app.client() ?: return
        val revision = _state.value.mission?.takeIf { it.mission.id == missionId }?.revision
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(savingMission = true, error = null)
            try {
                client.transitionMission(
                    missionId,
                    TransitionMissionBody(
                        clientCommandId = UUID.randomUUID().toString(),
                        toState = toState,
                        reason = reason?.trim()?.ifEmpty { null },
                        expectedVersion = revision,
                    ),
                )
                if (started != pairing) return@launch
                _state.value = _state.value.copy(
                    savingMission = false,
                    message = "Moved to ${missionStateName(toState).lowercase()}.",
                )
                openMission(missionId)
                loadMissions()
            } catch (error: Exception) {
                if (started != pairing) return@launch
                _state.value = _state.value.copy(savingMission = false, error = missionProblem(error))
                // A conflict means the screen is out of date: show the latest, keep the message.
                if (error is BrainError && error.status == 409) openMission(missionId, keepError = true)
            }
        }
    }

    /**
     * Open questions across open missions. There is no list endpoint for them yet, so this reads
     * the snapshot of each open mission that has any (or whose count is unknown), in parallel.
     */
    fun loadOpenQuestions(keepError: Boolean = false) {
        val started = pairing
        val client = app.client() ?: return
        viewModelScope.launch {
            if (started != pairing) return@launch
            _state.value = _state.value.copy(loadingQuestions = true)
            try {
                val spaces = client.me().spaces.map { it.id }
                val missions = if (spaces.isEmpty()) emptyList() else client.listMissions(spaces).items
                val withLoops = missions.filter { (it.openLoopCount ?: 1) > 0 }
                val snapshots = withLoops.map { m ->
                    async { runCatching { client.mission(m.id, spaces) }.getOrNull() }
                }.awaitAll().filterNotNull()
                val questions = snapshots.flatMap { snap ->
                    snap.openLoops.map { OpenQuestion(it, snap.mission.id, snap.mission.title, snap.mission.spaceId) }
                }
                if (started != pairing) return@launch
                _state.value = _state.value.copy(
                    openQuestions = orderOpenQuestions(questions),
                    missions = missions,
                    loadingQuestions = false,
                    error = if (keepError) _state.value.error else null,
                )
            } catch (error: Exception) {
                if (started != pairing) return@launch
                _state.value = _state.value.copy(loadingQuestions = false, error = missionProblem(error))
            }
        }
    }

    private fun reloadAfterAnswer(missionId: String): (Boolean) -> Unit = { keepError ->
        loadOpenQuestions(keepError)
        if (_state.value.mission?.mission?.id == missionId) openMission(missionId, keepError)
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

    /**
     * Queue a finished recording.
     *
     * Everything here is local: hash, measure, write a row. No network call, because §17.3
     * requires capture to work with the server unreachable and the only way to guarantee that
     * is for the capture path never to touch it.
     */
    fun enqueue(recording: RecordingService.Recording, title: String?, diarize: Boolean) {
        val spaceId = _state.value.spaceId
        if (spaceId == null) {
            _state.value = _state.value.copy(
                error = "No space to record into. Pair this phone with your Brain Server first.",
            )
            return
        }

        viewModelScope.launch {
            val note = OutboxNote(
                id = UUID.randomUUID().toString(),
                filePath = recording.file.absolutePath,
                mediaType = recording.mediaType,
                byteSize = recording.file.length(),
                contentHash = sha256Of(recording.file),
                durationMs = recording.durationMs,
                spaceId = spaceId,
                title = title?.takeIf { it.isNotBlank() },
                diarize = diarize,
                recordedAtEpochMs = System.currentTimeMillis() - recording.durationMs,
            )
            dao.insert(note)
        }
    }

    /** Where recordings live until they are sent. Private to the app, cleared on uninstall. */
    fun newRecordingFile(): File =
        File(app.filesDir, "recordings").apply { mkdirs() }
            .resolve("${UUID.randomUUID()}.ogg")

    fun discard(note: OutboxNote) {
        viewModelScope.launch {
            runCatching { File(note.filePath).delete() }
            dao.delete(note.id)
        }
    }
}
