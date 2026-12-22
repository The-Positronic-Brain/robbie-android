package org.positronicbrain.robbie.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Moving a mission to another organization: online only and never queued. Its questions and
 * history go with it; notes and claims stay where they are and leave it.
 */

/** `GET /v1/missions/{id}/move`: without a target only [canMove] means anything. */
@Serializable
data class MissionMovePreview(
    @SerialName("can_move") val canMove: Boolean = false,
    @SerialName("notes_unlinked") val notesUnlinked: Int = 0,
    @SerialName("claims_unlinked") val claimsUnlinked: Int = 0,
)

/** `POST /v1/missions/{id}/move`. */
@Serializable
data class MissionMoved(
    @SerialName("space_id") val spaceId: String,
    val version: Int? = null,
)

fun MissionListItem.movedTo(spaceId: String): MissionListItem = copy(spaceId = spaceId)

/** The snapshot as it stands once moved, before it is read again: nothing that stayed behind. */
fun MissionSnapshot.after(moved: MissionMoved): MissionSnapshot = copy(
    mission = mission.copy(spaceId = moved.spaceId),
    version = moved.version,
    verifiedClaims = emptyList(),
    claimsNeedingReview = emptyList(),
    openContradictions = emptyList(),
    linkedNotes = linkedNotes?.let { emptyList() },
    suggestedNotes = emptyList(),
    entities = emptyList(),
)

fun moveTargets(spaces: List<Space>, sourceId: String): List<Space> =
    spaces.writable().filter { it.id != sourceId }.inDisplayOrder()

/** What the person reads before moving. [source] null when it is not known. */
fun moveWords(source: Space?, target: Space, preview: MissionMovePreview): List<String> {
    val who = if (target.isPersonal) "Only you" else "Everybody in ${target.label}"
    val from = source?.label ?: "the old organization"
    val notes = preview.notesUnlinked
    val claims = preview.claimsUnlinked
    return listOfNotNull(
        "$who will see it, with its questions and decisions.",
        "People in $from will no longer see it.".takeIf { source?.isPersonal == false },
        when {
            notes == 1 -> "1 note stays in $from and leaves the mission."
            notes > 1 -> "$notes notes stay in $from and leave the mission."
            else -> null
        },
        when {
            claims == 1 -> "1 claim stays in $from and leaves the mission."
            claims > 1 -> "$claims claims stay in $from and leave the mission."
            else -> null
        },
        "Links to those notes are not restored if you move it back.".takeIf { notes > 0 },
    )
}

/**
 * How many things for this mission are still to be sent from this phone. Sent after a move they
 * would arrive at the organization it left, so the move waits for them.
 */
fun heldForMission(
    missionId: String,
    openLoopIds: Set<String>,
    commands: List<PendingCommand>,
    recordings: List<OutboxNote>,
    accountId: String?,
): Int {
    fun speaksOfIt(command: PendingCommand): Boolean {
        val payload = runCatching { Json.parseToJsonElement(command.payload) as JsonObject }.getOrNull() ?: return false
        fun text(key: String) = (payload[key] as? JsonPrimitive)?.content
        return text("mission_id") == missionId || text("open_loop_id") in openLoopIds
    }
    return commands.count {
        it.accountId == accountId && it.state == PendingCommand.STATE_PENDING && speaksOfIt(it)
    } + recordings.count {
        it.accountId == accountId && it.missionId == missionId &&
            (it.state == OutboxNote.STATE_PENDING || it.state == OutboxNote.STATE_SENDING)
    }
}

fun heldWords(held: Int): String =
    (if (held == 1) "1 change for this mission is" else "$held changes for this mission are") +
        " still on this phone. It can move once " + (if (held == 1) "it has" else "they have") + " been sent."

fun moveProblem(error: Exception): String = when {
    error is BrainError && error.status == 403 -> "You may not move this mission there."
    error is BrainError && error.status == 404 -> "The mission or that organization is no longer here."
    error is BrainError && error.status == 409 -> "The mission changed in the meantime. Try again."
    error is BrainError && !error.retryable -> error.message ?: "The mission could not be moved."
    else -> "The mission was not moved: the server could not be reached."
}
