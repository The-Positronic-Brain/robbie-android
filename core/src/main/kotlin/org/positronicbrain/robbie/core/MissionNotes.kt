package org.positronicbrain.robbie.core

import java.time.Instant
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/*
 * Which notes belong to a mission (server ADR 0027). A person says so; the server only suggests.
 * Wire shapes mirror `packages/contracts/src/missions.ts`.
 */

@Serializable
data class SuggestionEntity(val id: String, val name: String)

@Serializable
data class SuggestionClaim(val id: String, val statement: String)

@Serializable
data class SuggestionReason(
    val kind: String,
    val terms: List<String> = emptyList(),
    val entity: SuggestionEntity? = null,
    val claim: SuggestionClaim? = null,
)

@Serializable
data class LinkedNoteClaim(
    val id: String,
    val statement: String,
    @SerialName("review_state") val reviewState: String = "proposed",
    @SerialName("needs_review_reason") val needsReviewReason: String? = null,
    @SerialName("source_corrected") val sourceCorrected: Boolean = false,
)

@Serializable
data class LinkedNote(
    @SerialName("evidence_id") val evidenceId: String,
    val title: String? = null,
    val kind: String = NOTE_KIND_TEXT,
    @SerialName("created_at") val createdAt: String,
    val claims: List<LinkedNoteClaim> = emptyList(),
    /** Which decision this is, to name in the next one. Null from a server that does not say. */
    @SerialName("decision_version") val decisionVersion: Int? = null,
)

@Serializable
data class SuggestedNote(
    @SerialName("evidence_id") val evidenceId: String,
    val title: String? = null,
    val kind: String = NOTE_KIND_TEXT,
    @SerialName("created_at") val createdAt: String,
    val reason: SuggestionReason,
    @SerialName("decision_version") val decisionVersion: Int? = null,
)

@Serializable
data class MissionEntity(val id: String, val name: String, val kind: String = "")

@Serializable
data class EntitySummary(
    val id: String,
    @SerialName("space_id") val spaceId: String,
    val name: String,
    val kind: String = "",
)

@Serializable
data class EntityList(val items: List<EntitySummary> = emptyList(), val truncated: Boolean = false)

@Serializable
data class NoteMission(
    @SerialName("mission_id") val missionId: String,
    val title: String,
    val state: String = MissionStates.ACTIVE,
    @SerialName("decision_version") val decisionVersion: Int? = null,
)

@Serializable
data class SuggestedMission(
    @SerialName("mission_id") val missionId: String,
    val title: String,
    val state: String = MissionStates.ACTIVE,
    val reason: SuggestionReason,
    @SerialName("decision_version") val decisionVersion: Int? = null,
)

/** A mission this note was taken out of, or refused for. */
@Serializable
data class DismissedMission(
    @SerialName("mission_id") val missionId: String,
    @SerialName("decision_version") val decisionVersion: Int? = null,
)

/** `GET /v1/evidence/{id}/missions`. */
@Serializable
data class NoteMissions(
    @SerialName("evidence_id") val evidenceId: String,
    val confirmed: List<NoteMission> = emptyList(),
    val suggested: List<SuggestedMission> = emptyList(),
    val dismissed: List<DismissedMission> = emptyList(),
)

/** A note waiting for a yes or a no. */
@Serializable
data class WaitingNote(
    @SerialName("evidence_id") val evidenceId: String,
    @SerialName("space_id") val spaceId: String,
    val title: String? = null,
    val kind: String = NOTE_KIND_TEXT,
    @SerialName("created_at") val createdAt: String,
    val excerpt: String = "",
    val missions: List<SuggestedMission> = emptyList(),
)

@Serializable
data class MissionSuggestionList(
    val items: List<WaitingNote> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
)

interface MissionSuggestionsApi {
    suspend fun missionSuggestions(spaceIds: List<String>, cursor: String? = null): MissionSuggestionList
}

/** The most spaces one request for suggestions may name. */
const val MAX_SUGGESTION_SPACES = 10

/**
 * Every note waiting for a decision, ten spaces at a time, each batch following its own cursor
 * past empty pages. Newest first. Null when the server is too old to suggest anything.
 */
suspend fun MissionSuggestionsApi.waitingNotes(spaceIds: List<String>): List<WaitingNote>? {
    return try {
        spaceIds.distinct().chunked(MAX_SUGGESTION_SPACES).flatMap { batch ->
            collectAllPages { cursor ->
                missionSuggestions(batch, cursor).let { it.items to it.nextCursor }
            }
        }.distinctBy { it.evidenceId }
            .sortedByDescending { runCatching { Instant.parse(it.createdAt) }.getOrDefault(Instant.EPOCH) }
    } catch (error: BrainError) {
        if (error.status != 404) throw error
        null
    }
}

/** Why a note may belong to a mission, in words a person can check. */
fun reasonText(reason: SuggestionReason): String {
    val words = reason.terms.joinToString(", ") { "“$it”" }
    return when (reason.kind) {
        "entity" -> "Mentions ${reason.entity?.name ?: words}, which the mission is about."
        "name" -> if (words.isEmpty()) "Says the mission's name." else "Says $words, the mission's name or close to it."
        "topic" -> {
            val claim = reason.claim?.statement?.let { ", as in the accepted claim “$it”" }.orEmpty()
            if (words.isEmpty()) "Talks about the same thing$claim." else "Talks about $words$claim."
        }
        "wording" -> if (words.isEmpty()) "Uses similar words." else "Shares the words $words."
        else -> "Looks related."
    }
}

// --- Commands, queued ----------------------------------------------------------------------
// Each states an outcome, so none carries an expected_version. A note's decision names instead
// the decision it was taken on, so that an old answer cannot undo a newer one.

private const val LINK = "mission.link_note"
private const val UNLINK = "mission.unlink_note"
private const val DISMISS = "mission.dismiss_note"
private const val SET_ENTITIES = "mission.set_entities"

enum class NoteDecision(val commandType: String) { LINK_NOTE(LINK), UNLINK_NOTE(UNLINK), DISMISS_NOTE(DISMISS) }

fun missionNoteCommand(
    decision: NoteDecision,
    spaceId: String,
    missionId: String,
    evidenceId: String,
    /** Left out when the server never said. */
    expectedDecisionVersion: Int? = null,
): PendingCommand = PendingCommand.of(
    spaceId = spaceId,
    commandType = decision.commandType,
    payload = buildJsonObject {
        put("mission_id", missionId)
        put("evidence_id", evidenceId)
        expectedDecisionVersion?.let { put("expected_decision_version", it) }
    },
)

/**
 * The version a new decision about [link] should name, given what the person [seen] and what this
 * phone has already queued: one more than an unsent decision named, or what the server answered
 * to a sent one, unless the screen has since shown something newer.
 */
fun expectedDecisionVersion(commands: List<PendingCommand>, link: NoteLink, seen: Int?): Int? {
    val last = commands.sortedWith(IN_QUEUE_ORDER).lastOrNull { command ->
        command.state != PendingCommand.STATE_REFUSED &&
            NoteDecision.entries.any { it.commandType == command.commandType } &&
            command.payloadJson()?.let {
                it.text("mission_id") == link.missionId && it.text("evidence_id") == link.evidenceId
            } == true
    } ?: return seen
    if (last.state == PendingCommand.STATE_PENDING) {
        return last.payloadJson()?.text("expected_decision_version")?.toIntOrNull()?.plus(1)
    }
    val answered = last.decisionVersion ?: return seen
    return maxOf(answered, seen ?: answered)
}

/** Queues a decision behind whatever this account already queued about the same pair. */
suspend fun queueNoteDecision(
    dao: CommandDao,
    decision: NoteDecision,
    spaceId: String,
    link: NoteLink,
    seen: Int?,
    accountId: String?,
): PendingCommand {
    val mine = dao.all().filter { it.accountId == accountId }
    val command = missionNoteCommand(
        decision, spaceId, link.missionId, link.evidenceId, expectedDecisionVersion(mine, link, seen),
    ).copy(accountId = accountId)
    dao.insert(command)
    return command
}

fun missionEntitiesCommand(spaceId: String, missionId: String, entityIds: List<String>): PendingCommand =
    PendingCommand.of(
        spaceId = spaceId,
        commandType = SET_ENTITIES,
        payload = buildJsonObject {
            put("mission_id", missionId)
            putJsonArray("entity_ids") { entityIds.forEach { add(it) } }
        },
    )

private fun PendingCommand.payloadJson(): JsonObject? =
    runCatching { Json.parseToJsonElement(payload) as? JsonObject }.getOrNull()

private fun PendingCommand.waitingPayload(): JsonObject? =
    if (state != PendingCommand.STATE_PENDING) null else payloadJson()

private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.content

data class NoteLink(val missionId: String, val evidenceId: String)

/** What this phone has decided and not yet sent; the latest decision on a pair wins. */
fun pendingNoteDecisions(commands: List<PendingCommand>): Map<NoteLink, NoteDecision> {
    val decided = linkedMapOf<NoteLink, NoteDecision>()
    commands.sortedWith(IN_QUEUE_ORDER).forEach { command ->
        val decision = NoteDecision.entries.firstOrNull { it.commandType == command.commandType }
            ?: return@forEach
        val payload = command.waitingPayload() ?: return@forEach
        val mission = payload.text("mission_id") ?: return@forEach
        val note = payload.text("evidence_id") ?: return@forEach
        decided[NoteLink(mission, note)] = decision
    }
    return decided
}

/** Mission id to the entity set queued for it. */
fun pendingEntities(commands: List<PendingCommand>): Map<String, List<String>> = commands
    .filter { it.commandType == SET_ENTITIES }
    .sortedWith(IN_QUEUE_ORDER)
    .mapNotNull { command ->
        val payload = command.waitingPayload() ?: return@mapNotNull null
        val mission = payload.text("mission_id") ?: return@mapNotNull null
        val ids = payload["entity_ids"] as? JsonArray ?: return@mapNotNull null
        mission to ids.mapNotNull { (it as? JsonPrimitive)?.content }
    }.toMap()

/** Everything the screens read out of the queued payloads, parsed once per change of the queue. */
data class QueuedView(
    val answeredLoops: Set<String> = emptySet(),
    val newMissions: List<PendingMission> = emptyList(),
    val refusedMissions: List<RefusedMission> = emptyList(),
    val missionMoves: Map<String, String> = emptyMap(),
    val noteDecisions: Map<NoteLink, NoteDecision> = emptyMap(),
    val entities: Map<String, List<String>> = emptyMap(),
)

fun queuedView(commands: List<PendingCommand>) = QueuedView(
    answeredLoops = commands
        .filter { it.state != PendingCommand.STATE_REFUSED && it.state != PendingCommand.STATE_SENT }
        .mapNotNull { it.decidedOpenLoopId() }
        .toSet(),
    newMissions = pendingMissions(commands),
    refusedMissions = refusedMissions(commands),
    missionMoves = pendingMissionMoves(commands),
    noteDecisions = pendingNoteDecisions(commands),
    entities = pendingEntities(commands),
)

suspend fun queuedViewOffMain(
    commands: List<PendingCommand>,
    context: CoroutineContext = Dispatchers.Default,
): QueuedView = withContext(context) { queuedView(commands) }

/** The entities of one space, so that another's are never offered. */
data class EntityChoices(val spaceId: String, val items: List<EntitySummary>) {
    fun of(space: String): List<EntitySummary>? = items.takeIf { space == spaceId }
}

/** For answers that may arrive out of order: only the last question's is taken. */
class LatestRequest<K> {
    private var issued = 0L
    private var asked: K? = null

    fun begin(key: K): Long {
        asked = key
        return ++issued
    }

    fun isCurrent(ticket: Long, key: K): Boolean = ticket == issued && key == asked
}

/** A linked note as a mission screen lists it; [waiting] means the server has not heard yet. */
data class MissionNoteRow(
    val evidenceId: String,
    val title: String?,
    val kind: String,
    val createdAt: String?,
    val claims: List<LinkedNoteClaim> = emptyList(),
    val waiting: Boolean = false,
    val decisionVersion: Int? = null,
)

data class MissionNotes(val linked: List<MissionNoteRow>, val suggested: List<SuggestedNote>)

/** A mission's notes with what is still queued here already applied. Null on an older server. */
fun missionNotes(snapshot: MissionSnapshot, decisions: Map<NoteLink, NoteDecision>): MissionNotes? {
    val linked = snapshot.linkedNotes ?: return null
    val mine = decisions.filterKeys { it.missionId == snapshot.mission.id }
        .mapKeys { it.key.evidenceId }
    val known = linked.map { it.evidenceId }.toSet()
    val added = mine.filter { it.value == NoteDecision.LINK_NOTE && it.key !in known }.keys.map { id ->
        val from = snapshot.suggestedNotes.firstOrNull { it.evidenceId == id }
        MissionNoteRow(id, from?.title, from?.kind ?: NOTE_KIND_TEXT, from?.createdAt, waiting = true)
    }
    val rows = linked.filter { mine[it.evidenceId] != NoteDecision.UNLINK_NOTE }
        .map {
            MissionNoteRow(
                it.evidenceId, it.title, it.kind, it.createdAt, it.claims,
                decisionVersion = it.decisionVersion,
            )
        }
    return MissionNotes(
        added + rows,
        snapshot.suggestedNotes.filter { it.evidenceId !in mine && it.evidenceId !in known },
    )
}

data class NoteMissionRow(
    val missionId: String,
    val title: String,
    val waiting: Boolean = false,
    val decisionVersion: Int? = null,
)

data class NoteMissionChoices(
    val linked: List<NoteMissionRow>,
    val suggested: List<SuggestedMission>,
    /** What "Add to a mission" offers: open missions of the note's own space, not linked yet. */
    val addable: List<MissionListItem>,
    /** The `decision_version` the server gave for an addable mission, by mission id. */
    val addableVersions: Map<String, Int> = emptyMap(),
)

fun noteMissionChoices(
    evidenceId: String,
    spaceId: String,
    answer: NoteMissions?,
    missions: List<MissionListItem>,
    decisions: Map<NoteLink, NoteDecision>,
): NoteMissionChoices {
    val mine = decisions.filterKeys { it.evidenceId == evidenceId }
        .mapKeys { it.key.missionId }
    val confirmed = answer?.confirmed.orEmpty()
    val known = confirmed.map { it.missionId }.toSet()
    val added = mine.filter { it.value == NoteDecision.LINK_NOTE && it.key !in known }.keys.map { id ->
        val title = missions.firstOrNull { it.id == id }?.title
            ?: answer?.suggested?.firstOrNull { it.missionId == id }?.title
        NoteMissionRow(id, title ?: "A mission", waiting = true)
    }
    val linked = added + confirmed.filter { mine[it.missionId] != NoteDecision.UNLINK_NOTE }
        .map { NoteMissionRow(it.missionId, it.title, decisionVersion = it.decisionVersion) }
    val taken = linked.map { it.missionId }.toSet()
    return NoteMissionChoices(
        linked,
        answer?.suggested.orEmpty().filter { it.missionId !in mine && it.missionId !in taken },
        missions.filter { it.spaceId == spaceId && it.id !in taken && !isTerminalMissionState(it.state) },
        (
            answer?.suggested.orEmpty().map { it.missionId to it.decisionVersion } +
                answer?.dismissed.orEmpty().map { it.missionId to it.decisionVersion }
            ).mapNotNull { (id, version) -> version?.let { id to it } }.toMap(),
    )
}

/** [waiting] without what has already been decided here. */
fun stillWaiting(waiting: List<WaitingNote>, decided: Map<NoteLink, NoteDecision>): List<WaitingNote> {
    return waiting.mapNotNull { note ->
        // A note linked to one of its suggestions is no longer waiting at all.
        if (note.missions.any { decided[NoteLink(it.missionId, note.evidenceId)] == NoteDecision.LINK_NOTE }) {
            return@mapNotNull null
        }
        val left = note.missions.filter { NoteLink(it.missionId, note.evidenceId) !in decided }
        if (left.isEmpty()) null else note.copy(missions = left)
    }
}
