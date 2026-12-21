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
    val revision: Int = 0,
    @SerialName("open_loops") val openLoops: List<OpenLoop> = emptyList(),
    @SerialName("recent_decisions") val recentDecisions: List<MissionDecision> = emptyList(),
    @SerialName("verified_claims") val verifiedClaims: List<MissionClaim> = emptyList(),
    @SerialName("claims_needing_review") val claimsNeedingReview: List<MissionClaimInDoubt> = emptyList(),
    @SerialName("open_contradictions") val openContradictions: List<MissionContradiction> = emptyList(),
    val artifacts: List<MissionArtifact> = emptyList(),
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

/** An open question with the mission it belongs to, for a list across missions. */
data class OpenQuestion(
    val loop: OpenLoop,
    val missionId: String,
    val missionTitle: String,
    val spaceId: String,
)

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
