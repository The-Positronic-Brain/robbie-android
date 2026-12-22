package org.positronicbrain.robbie.core

import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * Missions and their open questions (spec §9.5), as the phone reads and acts on them.
 *
 * The wire shapes mirror `packages/contracts/src/missions.ts`; the rules below them (which way a
 * mission may move, which moves need a reason, how the list is grouped and the questions ordered)
 * mirror the server's own state machine so the phone offers only what the server will accept.
 * All of it is pure, so it is tested on the JVM.
 */

// --- Wire shapes ---------------------------------------------------------------------------

/** One mission in full: `MissionSnapshot.mission`. */
@Serializable
data class Mission(
    val id: String,
    @SerialName("space_id") val spaceId: String,
    val title: String,
    val objective: String = "",
    @SerialName("definition_of_done") val definitionOfDone: String? = null,
    val state: String = "active",
    @SerialName("state_reason") val stateReason: String? = null,
    val priority: Int = 0,
    @SerialName("due_at") val dueAt: String? = null,
    @SerialName("closed_at") val closedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    val sensitivity: String? = null,
)

/**
 * An unresolved question or dependency on a mission. [proposedAnswer] is an agent's answer that
 * no person has confirmed: the loop is still open, and only a person closes it (ADR 0023).
 */
@Serializable
data class OpenLoop(
    val id: String,
    val question: String,
    @SerialName("loop_type") val loopType: String = "question",
    @SerialName("blocked_on") val blockedOn: String? = null,
    @SerialName("due_at") val dueAt: String? = null,
    @SerialName("proposed_answer") val proposedAnswer: String? = null,
    @SerialName("proposed_at") val proposedAt: String? = null,
)

@Serializable
data class MissionDecision(
    val id: String,
    val title: String,
    val statement: String = "",
    @SerialName("decided_at") val decidedAt: String? = null,
)

@Serializable
data class MissionClaim(val id: String, val statement: String, val confidence: Double? = null)

@Serializable
data class MissionClaimInDoubt(val id: String, val statement: String, val reason: String = "")

@Serializable
data class MissionContradiction(
    val id: String,
    @SerialName("claim_a_id") val claimAId: String,
    @SerialName("claim_b_id") val claimBId: String,
    @SerialName("claim_a_statement") val claimAStatement: String,
    @SerialName("claim_b_statement") val claimBStatement: String,
)

@Serializable
data class MissionArtifact(
    val id: String,
    val name: String,
    @SerialName("artifact_type") val artifactType: String = "",
    val uri: String? = null,
)

/** `GET /v1/missions/{id}`: everything needed to pick a mission back up (§26). */
@Serializable
data class MissionSnapshot(
    val mission: Mission,
    /** What the next command on this mission names as `expected_version`; null from an older server. */
    val version: Int? = null,
    /** A journal position, for context packs. Never an `expected_version`. */
    val revision: Int = 0,
    @SerialName("open_loops") val openLoops: List<OpenLoop> = emptyList(),
    @SerialName("recent_decisions") val recentDecisions: List<MissionDecision> = emptyList(),
    @SerialName("verified_claims") val verifiedClaims: List<MissionClaim> = emptyList(),
    @SerialName("claims_needing_review") val claimsNeedingReview: List<MissionClaimInDoubt> = emptyList(),
    @SerialName("open_contradictions") val openContradictions: List<MissionContradiction> = emptyList(),
    val artifacts: List<MissionArtifact> = emptyList(),
    /** Null from a server that predates notes in missions (ADR 0027). */
    @SerialName("linked_notes") val linkedNotes: List<LinkedNote>? = null,
    @SerialName("suggested_notes") val suggestedNotes: List<SuggestedNote> = emptyList(),
    val entities: List<MissionEntity> = emptyList(),
)

/**
 * One journal event on a mission's timeline. `sequence` is a Postgres bigint the server converts
 * to a number today; read as a primitive so a string would decode too.
 */
@Serializable
data class TimelineEntry(
    @SerialName("sequence") private val sequenceRaw: JsonPrimitive? = null,
    @SerialName("event_type") val eventType: String,
    @SerialName("aggregate_type") val aggregateType: String? = null,
    @SerialName("aggregate_id") val aggregateId: String? = null,
    @SerialName("actor_id") val actorId: String? = null,
    @SerialName("occurred_at") val occurredAt: String,
    val payload: JsonElement? = null,
) {
    val sequence: Long get() = sequenceRaw?.content?.toLongOrNull() ?: 0L
}

@Serializable
data class MissionTimeline(
    val items: List<TimelineEntry> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class CreateMissionBody(
    @SerialName("client_command_id") val clientCommandId: String,
    @SerialName("space_id") val spaceId: String,
    val title: String,
    val objective: String,
    @SerialName("definition_of_done") val definitionOfDone: String? = null,
    val priority: Int? = null,
    @SerialName("due_at") val dueAt: String? = null,
)

@Serializable
data class CreateMissionResult(
    @SerialName("mission_id") val missionId: String,
    val status: String = "accepted",
    val state: String = "draft",
)

@Serializable
data class TransitionMissionBody(
    @SerialName("client_command_id") val clientCommandId: String,
    @SerialName("to_state") val toState: String,
    val reason: String? = null,
    @SerialName("expected_version") val expectedVersion: Int? = null,
)

@Serializable
data class TransitionMissionResult(
    @SerialName("mission_id") val missionId: String,
    val from: String? = null,
    val to: String,
    val status: String = "accepted",
)

// --- The lifecycle (mirrors the server's state machine) -------------------------------------

object MissionStates {
    const val DRAFT = "draft"
    const val ACTIVE = "active"
    const val BLOCKED = "blocked"
    const val REVIEW = "review"
    const val DONE = "done"
    const val ABANDONED = "abandoned"

    val ALL = listOf(DRAFT, ACTIVE, BLOCKED, REVIEW, DONE, ABANDONED)

    /** Still open: where something newly said can be filed. */
    val OPEN = listOf(DRAFT, ACTIVE, BLOCKED, REVIEW)
}

private val TRANSITIONS: Map<String, List<String>> = mapOf(
    MissionStates.DRAFT to listOf(MissionStates.ACTIVE, MissionStates.ABANDONED),
    MissionStates.ACTIVE to listOf(
        MissionStates.BLOCKED, MissionStates.REVIEW, MissionStates.DONE, MissionStates.ABANDONED,
    ),
    MissionStates.BLOCKED to listOf(MissionStates.ACTIVE, MissionStates.ABANDONED, MissionStates.REVIEW),
    MissionStates.REVIEW to listOf(
        MissionStates.ACTIVE, MissionStates.DONE, MissionStates.BLOCKED, MissionStates.ABANDONED,
    ),
    MissionStates.DONE to listOf(MissionStates.ACTIVE),
    MissionStates.ABANDONED to listOf(MissionStates.ACTIVE),
)

private val REQUIRES_REASON = setOf(MissionStates.BLOCKED, MissionStates.ABANDONED, MissionStates.DONE)

fun isTerminalMissionState(state: String): Boolean =
    state == MissionStates.DONE || state == MissionStates.ABANDONED

fun canTransitionMission(from: String, to: String): Boolean =
    from != to && TRANSITIONS[from]?.contains(to) == true

/** The server refuses these without a reason: the state alone does not record why. */
fun transitionNeedsReason(to: String): Boolean = to in REQUIRES_REASON

/** One move a person can make on a mission, worded as the button that makes it. */
data class MissionAction(
    val toState: String,
    val label: String,
    val needsReason: Boolean,
    /** The move a person most likely wants next; the screen gives it the filled button. */
    val primary: Boolean,
    /** Closing or abandoning: the screen asks before sending it. */
    val closes: Boolean,
)

/**
 * What a person may do with a mission in [state], most likely first.
 *
 * Only transitions the server allows. The phone acts as the person (a paired device carries the
 * person's identity), so closing and reopening are offered; an agent would get 403 for those.
 */
fun missionActions(state: String): List<MissionAction> {
    val allowed = TRANSITIONS[state].orEmpty()
    val order = when (state) {
        MissionStates.DRAFT -> listOf(MissionStates.ACTIVE, MissionStates.ABANDONED)
        MissionStates.ACTIVE -> listOf(
            MissionStates.REVIEW, MissionStates.DONE, MissionStates.BLOCKED, MissionStates.ABANDONED,
        )
        MissionStates.BLOCKED -> listOf(MissionStates.ACTIVE, MissionStates.REVIEW, MissionStates.ABANDONED)
        MissionStates.REVIEW -> listOf(
            MissionStates.DONE, MissionStates.ACTIVE, MissionStates.BLOCKED, MissionStates.ABANDONED,
        )
        else -> listOf(MissionStates.ACTIVE)
    }
    return order.filter { it in allowed }.mapIndexed { index, to ->
        MissionAction(
            toState = to,
            label = actionLabel(state, to),
            needsReason = transitionNeedsReason(to),
            primary = index == 0,
            closes = isTerminalMissionState(to),
        )
    }
}

private fun actionLabel(from: String, to: String): String = when (to) {
    MissionStates.ACTIVE -> when (from) {
        MissionStates.DRAFT -> "Start"
        MissionStates.BLOCKED -> "Unblock"
        MissionStates.REVIEW -> "Back to work"
        else -> "Reopen"
    }
    MissionStates.REVIEW -> "Ready for review"
    MissionStates.DONE -> "Mark done"
    MissionStates.BLOCKED -> "Blocked"
    MissionStates.ABANDONED -> "Abandon"
    else -> to.replaceFirstChar { it.uppercase() }
}

fun missionStateName(state: String): String = when (state) {
    MissionStates.DRAFT -> "Draft"
    MissionStates.ACTIVE -> "Active"
    MissionStates.BLOCKED -> "Blocked"
    MissionStates.REVIEW -> "In review"
    MissionStates.DONE -> "Done"
    MissionStates.ABANDONED -> "Abandoned"
    else -> state.replaceFirstChar { it.uppercase() }
}

// --- The list, grouped ----------------------------------------------------------------------

/** A heading on the missions screen, in the order the groups are shown. */
enum class MissionGroupKind(val title: String) {
    /** In review: waiting on a person to close it or send it back. */
    NEEDS_YOU("Waiting for you"),
    BLOCKED("Blocked"),
    ACTIVE("Active"),
    DRAFT("Drafts"),
    CLOSED("Closed"),
}

data class MissionGroup(val kind: MissionGroupKind, val missions: List<MissionListItem>)

fun missionGroupOf(state: String): MissionGroupKind = when (state) {
    MissionStates.REVIEW -> MissionGroupKind.NEEDS_YOU
    MissionStates.BLOCKED -> MissionGroupKind.BLOCKED
    MissionStates.DRAFT -> MissionGroupKind.DRAFT
    MissionStates.DONE, MissionStates.ABANDONED -> MissionGroupKind.CLOSED
    else -> MissionGroupKind.ACTIVE
}

/**
 * Missions by status, the groups that need a person first, empty groups left out. Inside a
 * group: higher priority first, then the most recently touched, then by title so the order is
 * stable.
 */
fun groupMissions(missions: List<MissionListItem>): List<MissionGroup> {
    val byGroup = missions.groupBy { missionGroupOf(it.state) }
    return MissionGroupKind.entries.mapNotNull { kind ->
        byGroup[kind]?.sortedWith(
            compareByDescending<MissionListItem> { it.priority ?: 0 }
                .thenByDescending { it.updatedAt.orEmpty() }
                .thenBy { it.title.lowercase() },
        )?.let { MissionGroup(kind, it) }
    }
}

/**
 * Open questions across open missions, or null when any open mission's count is unknown (a list
 * remembered from the cache carries none). Unknown is never shown as zero.
 */
fun openQuestionTotal(missions: List<MissionListItem>): Int? {
    val open = missions.filter { !isTerminalMissionState(it.state) }
    var total = 0
    for (mission in open) total += mission.openLoopCount ?: return null
    return total
}

// --- Open questions -------------------------------------------------------------------------

/** Where an open question stands for the person reading it. */
enum class OpenQuestionState {
    /** An agent proposed an answer; one tap confirms it. */
    PROPOSED,
    /** Past its due date. */
    OVERDUE,
    OPEN,
}

/**
 * An open question for a list across missions. A loose question has no mission: [missionId] and
 * [missionTitle] are null and the screen shows no mission line for it.
 */
data class OpenQuestion(
    val loop: OpenLoop,
    val missionId: String?,
    val missionTitle: String?,
    val spaceId: String,
)

/** A row of `GET /v1/open-loops` as the question card reads it. */
fun OpenLoopListItem.toOpenQuestion(): OpenQuestion = OpenQuestion(
    loop = OpenLoop(
        id = id,
        question = question,
        loopType = loopType,
        blockedOn = blockedOn,
        dueAt = dueAt,
        // Only the agent's suggestion, never `answer`: that is a person's, and only on a loop
        // that is no longer open.
        proposedAnswer = proposal?.answer,
        proposedAt = proposal?.proposedAt,
    ),
    missionId = missionId,
    missionTitle = missionTitle?.takeIf { it.isNotBlank() },
    spaceId = spaceId,
)

/**
 * Read every page of a cursor-paged list, in order.
 *
 * Stops when the server sends no cursor, repeats one (a server that cannot advance would
 * otherwise loop forever), or [maxPages] is reached.
 */
suspend fun <T> collectAllPages(
    maxPages: Int = 25,
    fetch: suspend (cursor: String?) -> Pair<List<T>, String?>,
): List<T> {
    val all = mutableListOf<T>()
    val seen = mutableSetOf<String>()
    var cursor: String? = null
    repeat(maxPages) {
        val (items, next) = fetch(cursor)
        all += items
        if (next == null || !seen.add(next)) return all
        cursor = next
    }
    return all
}

fun openQuestionState(loop: OpenLoop, now: Instant = Instant.now()): OpenQuestionState {
    if (!loop.proposedAnswer.isNullOrBlank()) return OpenQuestionState.PROPOSED
    val due = loop.dueAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
    return if (due != null && due.isBefore(now)) OpenQuestionState.OVERDUE else OpenQuestionState.OPEN
}

/**
 * Proposed answers first (one tap from closed), then overdue, then the rest by due date (those
 * without one last), then by question so the order is stable.
 */
fun orderOpenQuestions(questions: List<OpenQuestion>, now: Instant = Instant.now()): List<OpenQuestion> =
    questions.sortedWith(
        compareBy<OpenQuestion> { openQuestionState(it.loop, now).ordinal }
            .thenBy { it.loop.dueAt ?: "~" }
            .thenBy { it.loop.question.lowercase() },
    )

fun loopTypeName(type: String): String = when (type) {
    "question" -> "Question"
    "waiting_on" -> "Waiting on"
    "risk" -> "Risk"
    "follow_up" -> "Follow-up"
    else -> type.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** `open_loop.answer` (§17.3), queued like every other decision so it survives a tunnel. */
fun openLoopAnswerCommand(spaceId: String, openLoopId: String, answer: String): PendingCommand =
    PendingCommand.of(
        spaceId = spaceId,
        commandType = "open_loop.answer",
        payload = buildJsonObject {
            put("open_loop_id", openLoopId)
            put("answer", answer.trim())
        },
    )

/** `open_loop.dismiss_answer`: discard an agent's proposed answer; the question stays open. */
fun openLoopDismissCommand(spaceId: String, openLoopId: String): PendingCommand =
    PendingCommand.of(
        spaceId = spaceId,
        commandType = "open_loop.dismiss_answer",
        payload = buildJsonObject { put("open_loop_id", openLoopId) },
    )

/** The open loop a queued answer or dismissal acts on, or null for any other command. */
fun PendingCommand.decidedOpenLoopId(): String? {
    if (commandType != "open_loop.answer" && commandType != "open_loop.dismiss_answer") return null
    return runCatching {
        (kotlinx.serialization.json.Json.parseToJsonElement(payload) as? JsonObject)
            ?.get("open_loop_id")
            ?.let { (it as? JsonPrimitive)?.content }
    }.getOrNull()
}

// --- Mission commands, queued ---------------------------------------------------------------

/**
 * `mission.create`: the direct route's body without its envelope fields (the command id and the
 * space travel in the envelope). With [startAfterCreate] the new mission is moved to active as
 * soon as the server has given it an id.
 */
fun missionCreateCommand(
    spaceId: String,
    title: String,
    objective: String,
    definitionOfDone: String?,
    startAfterCreate: Boolean,
): PendingCommand = PendingCommand.of(
    spaceId = spaceId,
    commandType = "mission.create",
    payload = buildJsonObject {
        put("title", title.trim())
        put("objective", objective.trim())
        definitionOfDone?.trim()?.takeIf { it.isNotEmpty() }?.let { put("definition_of_done", it) }
    },
    followUpState = if (startAfterCreate) MissionStates.ACTIVE else null,
)

/** `mission.transition`: the mission id is in the payload, the revision seen in the envelope. */
fun missionTransitionCommand(
    spaceId: String,
    missionId: String,
    toState: String,
    reason: String?,
    expectedVersion: Int?,
): PendingCommand = PendingCommand.of(
    spaceId = spaceId,
    commandType = "mission.transition",
    payload = buildJsonObject {
        put("mission_id", missionId)
        put("to_state", toState)
        reason?.trim()?.takeIf { it.isNotEmpty() }?.let { put("reason", it) }
    },
    expectedVersion = expectedVersion,
)

private fun PendingCommand.payloadObject(): JsonObject? =
    runCatching { kotlinx.serialization.json.Json.parseToJsonElement(payload) as? JsonObject }.getOrNull()

private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.content

private fun PendingCommand.isWaiting() = state == PendingCommand.STATE_PENDING

/** A mission created on this phone that the server has not yet confirmed. */
data class PendingMission(
    val clientCommandId: String,
    val spaceId: String,
    val title: String,
    val objective: String,
    /** The state it will be in once sent (a draft, or active when "start now" was chosen). */
    val willBe: String,
    val issuedAtEpochMs: Long,
)

/** The queued creations still waiting to be sent, oldest first. */
fun pendingMissions(commands: List<PendingCommand>): List<PendingMission> =
    commands.filter { it.commandType == "mission.create" && it.isWaiting() }
        .sortedWith(IN_QUEUE_ORDER)
        .mapNotNull { command ->
            val p = command.payloadObject() ?: return@mapNotNull null
            PendingMission(
                clientCommandId = command.clientCommandId,
                spaceId = command.spaceId,
                title = p.string("title").orEmpty(),
                objective = p.string("objective").orEmpty(),
                willBe = command.followUpState ?: MissionStates.DRAFT,
                issuedAtEpochMs = command.issuedAtEpochMs,
            )
        }

/** A mission creation the brain did not complete as asked, with the reason the person must read. */
data class RefusedMission(
    val command: PendingCommand,
    val title: String,
    val reason: String,
)

/**
 * Refused `mission.create` rows, newest first. They leave [pendingMissions], so without this the
 * card would vanish from the mission list and its reason would only be on the home screen.
 */
fun refusedMissions(commands: List<PendingCommand>): List<RefusedMission> =
    commands.filter { it.commandType == "mission.create" && it.state == PendingCommand.STATE_REFUSED }
        .sortedByDescending { it.issuedAtEpochMs }
        .map { command ->
            RefusedMission(
                command = command,
                title = command.payloadObject()?.string("title").orEmpty(),
                reason = command.refusedReason ?: "The brain refused this mission.",
            )
        }

/** Mission id → the state a queued, unsent move will put it in (the latest wins). */
fun pendingMissionMoves(commands: List<PendingCommand>): Map<String, String> {
    val moves = linkedMapOf<String, String>()
    commands.filter { it.commandType == "mission.transition" && it.isWaiting() }
        .sortedWith(IN_QUEUE_ORDER)
        .forEach { command ->
            val p = command.payloadObject() ?: return@forEach
            val id = p.string("mission_id") ?: return@forEach
            val to = p.string("to_state") ?: return@forEach
            moves[id] = to
        }
    return moves
}

/**
 * After `mission.create` is accepted for a "create and start", the move to [PendingCommand.followUpState]
 * (null when there is nothing to do or the server did not name the mission).
 */
fun missionStartFollowUp(command: PendingCommand, result: BatchedCommandResult): PendingCommand? {
    val to = command.followUpState ?: return null
    if (command.commandType != "mission.create") return null
    val body = result.result as? JsonObject ?: return null
    val id = body.string("missionId") ?: body.string("mission_id") ?: return null
    // The server refuses a queued move without the revision it applies to; the create's result
    // names it. Without one there is no safe start to write, and the caller says so.
    val version = body.string("version")?.toIntOrNull() ?: return null
    return missionTransitionCommand(command.spaceId, id, to, reason = null, expectedVersion = version)
        .copy(clientCommandId = followUpCommandId(command.clientCommandId))
}

/** The follow-up's id is a function of the create's, so a replayed create yields the same row. */
fun followUpCommandId(createId: String): String =
    java.util.UUID.nameUUIDFromBytes("mission.start:$createId".toByteArray()).toString()

/**
 * Why a command was refused, in words a person can act on. For a mission move or creation, a
 * 409 is "someone changed it first" and a 403 is the person-only rule of ADR 0023.
 */
fun refusalReason(commandType: String, problem: ProblemDetails?, versionSent: Boolean = false): String {
    val detail = problem?.detail?.takeIf { it.isNotBlank() } ?: problem?.title
    if (commandType == "claim.accept" && problem?.detail?.contains("'superseded' claim cannot be accepted") == true) {
        return PROPOSAL_REPLACED
    }
    if (commandType == "claim.accept" && problem?.status == 409 && problem.type.endsWith("version-conflict")) {
        // One queued by an older build named no version: the only thing that asks for one is a
        // corrected note. One that named it may have been overtaken by any change.
        return if (versionSent) {
            "This claim changed after you saw it, for example because its note was corrected, " +
                "so it was not accepted. Review it again."
        } else {
            "The note was corrected after this claim was proposed, so it was not accepted. " +
                "Review it again."
        }
    }
    if (commandType == "mission.dismiss_note" && problem?.status == 409) {
        return "That note was already linked to the mission, so it stays."
    }
    if (commandType.endsWith("_note") && problem?.status == 409) {
        return "Someone decided about that note and mission more recently. Their decision stands."
    }
    if (commandType.endsWith("_note") && problem?.status == 404) {
        return "That note or mission is gone, or they are no longer in the same organization."
    }
    if (commandType.startsWith("mission.")) {
        when (problem?.status) {
            409 -> return "The mission changed somewhere else in the meantime. Showing the latest; try again."
            403 -> return "The brain did not accept this phone as a person for that." +
                (detail?.let { " $it" } ?: "")
            404 -> return "That mission is gone, or in an organization this phone cannot see."
        }
    }
    return detail ?: "The server refused this."
}

// --- The timeline, in words -----------------------------------------------------------------

private fun JsonElement?.field(name: String): String? =
    ((this as? JsonObject)?.get(name) as? JsonPrimitive)
        ?.takeIf { it.isString || it.content != "null" }
        ?.content
        ?.takeIf { it != "null" && it.isNotBlank() }

/** One line of a mission's history: what happened, and why when the event says. */
data class TimelineLine(val text: String, val detail: String?, val kind: String)

/**
 * A journal event as a sentence. Unknown events are named by their type rather than dropped, so a
 * server that learns a new one does not make the history look shorter than it is.
 */
fun describeTimeline(entry: TimelineEntry): TimelineLine {
    val p = entry.payload
    return when (entry.eventType) {
        "mission.created" -> TimelineLine("Mission created", p.field("title"), "mission")
        "mission.transitioned" -> {
            val from = p.field("from")?.let(::missionStateName)
            val to = p.field("to")?.let(::missionStateName) ?: "a new state"
            TimelineLine(
                if (from != null) "Moved from $from to $to" else "Moved to $to",
                p.field("reason"),
                "mission",
            )
        }
        "open_loop.created" -> TimelineLine(
            "${loopTypeName(p.field("loop_type") ?: "question")} raised",
            null,
            "question",
        )
        "open_loop.answered" -> TimelineLine("Question answered", null, "question")
        "open_loop.answer_proposed" -> TimelineLine("An agent proposed an answer", null, "question")
        "open_loop.answer_dismissed" -> TimelineLine("Proposed answer dismissed", null, "question")
        "decision.recorded" -> TimelineLine("Decision recorded", p.field("title"), "decision")
        "outcome.recorded" -> TimelineLine(
            "Outcome recorded",
            p.field("result")?.replaceFirstChar { it.uppercase() },
            "decision",
        )
        "claim.proposed" -> TimelineLine("Claim proposed", null, "claim")
        "claim.accepted" -> TimelineLine("Claim accepted", null, "claim")
        "claim.reaffirmed" -> TimelineLine("Claim confirmed again", null, "claim")
        "claim.corrected" -> TimelineLine("Claim corrected", null, "claim")
        "claim.retracted" -> TimelineLine("Claim withdrawn", p.field("reason"), "claim")
        "contradiction.flagged" -> TimelineLine("Contradiction flagged", null, "claim")
        "contradiction.resolved" -> TimelineLine("Contradiction resolved", null, "claim")
        else -> TimelineLine(entry.eventType.replace('_', ' ').replace('.', ' '), null, "other")
    }
}

/** Newest first: the question on reopening a mission is "what happened last". */
fun timelineNewestFirst(entries: List<TimelineEntry>): List<TimelineEntry> =
    entries.sortedByDescending { it.sequence }

/** A trimmed title and objective are required by the server; say which is missing. */
fun missionDraftProblem(title: String, objective: String): String? = when {
    title.isBlank() -> "Give the mission a name."
    title.trim().length > 300 -> "Keep the name under 300 characters."
    objective.isBlank() -> "Say what the mission is for."
    else -> null
}
