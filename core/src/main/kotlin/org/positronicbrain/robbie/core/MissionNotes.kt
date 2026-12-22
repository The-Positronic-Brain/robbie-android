package org.positronicbrain.robbie.core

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
)

@Serializable
data class LinkedNote(
    @SerialName("evidence_id") val evidenceId: String,
    val title: String? = null,
    val kind: String = NOTE_KIND_TEXT,
    @SerialName("created_at") val createdAt: String,
    val claims: List<LinkedNoteClaim> = emptyList(),
)

@Serializable
data class SuggestedNote(
    @SerialName("evidence_id") val evidenceId: String,
    val title: String? = null,
    val kind: String = NOTE_KIND_TEXT,
    @SerialName("created_at") val createdAt: String,
    val reason: SuggestionReason,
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
)

@Serializable
data class SuggestedMission(
    @SerialName("mission_id") val missionId: String,
    val title: String,
    val state: String = MissionStates.ACTIVE,
    val reason: SuggestionReason,
)

/** `GET /v1/evidence/{id}/missions`. */
@Serializable
data class NoteMissions(
    @SerialName("evidence_id") val evidenceId: String,
    val confirmed: List<NoteMission> = emptyList(),
    val suggested: List<SuggestedMission> = emptyList(),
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

/**
 * Every note waiting for a decision, following the cursor past empty pages. Null when the server
 * is too old to suggest anything.
 */
suspend fun MissionSuggestionsApi.waitingNotes(spaceIds: List<String>): List<WaitingNote>? {
    if (spaceIds.isEmpty()) return emptyList()
    return try {
        collectAllPages { cursor ->
            missionSuggestions(spaceIds, cursor).let { it.items to it.nextCursor }
        }.distinctBy { it.evidenceId }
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
// Each states an outcome, so none carries an expected_version.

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
): PendingCommand = PendingCommand.of(
    spaceId = spaceId,
    commandType = decision.commandType,
    payload = buildJsonObject {
        put("mission_id", missionId)
        put("evidence_id", evidenceId)
    },
)

fun missionEntitiesCommand(spaceId: String, missionId: String, entityIds: List<String>): PendingCommand =
    PendingCommand.of(
        spaceId = spaceId,
        commandType = SET_ENTITIES,
        payload = buildJsonObject {
            put("mission_id", missionId)
            putJsonArray("entity_ids") { entityIds.forEach { add(it) } }
        },
    )

private fun PendingCommand.waitingPayload(): JsonObject? =
    if (state != PendingCommand.STATE_PENDING) null
    else runCatching { Json.parseToJsonElement(payload) as? JsonObject }.getOrNull()

private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.content

data class NoteLink(val missionId: String, val evidenceId: String)

/** What this phone has decided and not yet sent; the latest decision on a pair wins. */
fun pendingNoteDecisions(commands: List<PendingCommand>): Map<NoteLink, NoteDecision> {
    val decided = linkedMapOf<NoteLink, NoteDecision>()
    commands.sortedBy { it.issuedAtEpochMs }.forEach { command ->
        val decision = NoteDecision.entries.firstOrNull { it.commandType == command.commandType }
            ?: return@forEach
        val payload = command.waitingPayload() ?: return@forEach
        val mission = payload.text("mission_id") ?: return@forEach
        val note = payload.text("evidence_id") ?: return@forEach
        decided[NoteLink(mission, note)] = decision
    }
    return decided
}

/** The entity set queued for [missionId], or null when none is waiting. */
fun pendingEntities(commands: List<PendingCommand>, missionId: String): List<String>? = commands
    .filter { it.commandType == SET_ENTITIES }
    .sortedBy { it.issuedAtEpochMs }
    .mapNotNull { it.waitingPayload() }
    .lastOrNull { it.text("mission_id") == missionId }
    ?.let { payload -> (payload["entity_ids"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } }

/** A linked note as a mission screen lists it; [waiting] means the server has not heard yet. */
data class MissionNoteRow(
    val evidenceId: String,
    val title: String?,
    val kind: String,
    val createdAt: String?,
    val claims: List<LinkedNoteClaim> = emptyList(),
    val waiting: Boolean = false,
)

data class MissionNotes(val linked: List<MissionNoteRow>, val suggested: List<SuggestedNote>)

/** A mission's notes with what is still queued here already applied. Null on an older server. */
fun missionNotes(snapshot: MissionSnapshot, commands: List<PendingCommand>): MissionNotes? {
    val linked = snapshot.linkedNotes ?: return null
    val mine = pendingNoteDecisions(commands).filterKeys { it.missionId == snapshot.mission.id }
        .mapKeys { it.key.evidenceId }
    val known = linked.map { it.evidenceId }.toSet()
    val added = mine.filter { it.value == NoteDecision.LINK_NOTE && it.key !in known }.keys.map { id ->
        val from = snapshot.suggestedNotes.firstOrNull { it.evidenceId == id }
        MissionNoteRow(id, from?.title, from?.kind ?: NOTE_KIND_TEXT, from?.createdAt, waiting = true)
    }
    val rows = linked.filter { mine[it.evidenceId] != NoteDecision.UNLINK_NOTE }
        .map { MissionNoteRow(it.evidenceId, it.title, it.kind, it.createdAt, it.claims) }
    return MissionNotes(
        added + rows,
        snapshot.suggestedNotes.filter { it.evidenceId !in mine && it.evidenceId !in known },
    )
}

data class NoteMissionRow(val missionId: String, val title: String, val waiting: Boolean = false)

data class NoteMissionChoices(
    val linked: List<NoteMissionRow>,
    val suggested: List<SuggestedMission>,
    /** What "Add to a mission" offers: open missions of the note's own space, not linked yet. */
    val addable: List<MissionListItem>,
)

fun noteMissionChoices(
    evidenceId: String,
    spaceId: String,
    answer: NoteMissions?,
    missions: List<MissionListItem>,
    commands: List<PendingCommand>,
): NoteMissionChoices {
    val mine = pendingNoteDecisions(commands).filterKeys { it.evidenceId == evidenceId }
        .mapKeys { it.key.missionId }
    val confirmed = answer?.confirmed.orEmpty()
    val known = confirmed.map { it.missionId }.toSet()
    val added = mine.filter { it.value == NoteDecision.LINK_NOTE && it.key !in known }.keys.map { id ->
        val title = missions.firstOrNull { it.id == id }?.title
            ?: answer?.suggested?.firstOrNull { it.missionId == id }?.title
        NoteMissionRow(id, title ?: "A mission", waiting = true)
    }
    val linked = added + confirmed.filter { mine[it.missionId] != NoteDecision.UNLINK_NOTE }
        .map { NoteMissionRow(it.missionId, it.title) }
    val taken = linked.map { it.missionId }.toSet()
    return NoteMissionChoices(
        linked,
        answer?.suggested.orEmpty().filter { it.missionId !in mine && it.missionId !in taken },
        missions.filter { it.spaceId == spaceId && it.id !in taken && !isTerminalMissionState(it.state) },
    )
}

/** [waiting] without what has already been decided here. */
fun stillWaiting(waiting: List<WaitingNote>, commands: List<PendingCommand>): List<WaitingNote> {
    val decided = pendingNoteDecisions(commands)
    return waiting.mapNotNull { note ->
        // A note linked to one of its suggestions is no longer waiting at all.
        if (note.missions.any { decided[NoteLink(it.missionId, note.evidenceId)] == NoteDecision.LINK_NOTE }) {
            return@mapNotNull null
        }
        val left = note.missions.filter { NoteLink(it.missionId, note.evidenceId) !in decided }
        if (left.isEmpty()) null else note.copy(missions = left)
    }
}
